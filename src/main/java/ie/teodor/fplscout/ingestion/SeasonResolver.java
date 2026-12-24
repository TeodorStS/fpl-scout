package ie.teodor.fplscout.ingestion;

import java.time.Instant;
import java.time.ZoneOffset;

import org.springframework.stereotype.Component;

import ie.teodor.fplscout.domain.Season;
import ie.teodor.fplscout.fplclient.dto.BootstrapDto;
import ie.teodor.fplscout.fplclient.dto.EventDto;

/** Works out the season from FPL's own gameweeks, never from the system clock. */
@Component
public class SeasonResolver {

    /** For example "2026-27" when gameweek 1 closes in August 2026. */
    public Season resolve(BootstrapDto bootstrap) {
        if (bootstrap.events() == null) {
            throw new IllegalArgumentException("bootstrap has no gameweeks");
        }
        Instant gw1Deadline = bootstrap.events().stream()
                .filter(event -> event.id() == 1 && event.deadlineTime() != null)
                .map(EventDto::deadlineTime)
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("bootstrap has no gameweek 1 deadline"));
        int startYear = gw1Deadline.atZone(ZoneOffset.UTC).getYear();
        return new Season("%d-%02d".formatted(startYear, (startYear + 1) % 100), gw1Deadline, status(bootstrap));
    }

    private static Season.Status status(BootstrapDto bootstrap) {
        if (bootstrap.events().stream().allMatch(EventDto::finished)) {
            return Season.Status.FINISHED;
        }
        boolean started = bootstrap.events().stream().anyMatch(event -> event.isCurrent() || event.finished());
        return started ? Season.Status.ACTIVE : Season.Status.UPCOMING;
    }
}
