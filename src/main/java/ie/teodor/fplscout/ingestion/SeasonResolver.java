package ie.teodor.fplscout.ingestion;

import java.time.ZoneOffset;

import org.springframework.stereotype.Component;

import ie.teodor.fplscout.fplclient.dto.BootstrapDto;
import ie.teodor.fplscout.fplclient.dto.EventDto;

/** Names the season from the gameweek 1 deadline, never from the system clock. */
@Component
public class SeasonResolver {

    /** For example "2026-27" when gameweek 1 closes in August 2026. */
    public String resolve(BootstrapDto bootstrap) {
        if (bootstrap.events() == null) {
            throw new IllegalArgumentException("bootstrap has no gameweeks");
        }
        int startYear = bootstrap.events().stream()
                .filter(event -> event.id() == 1 && event.deadlineTime() != null)
                .map(EventDto::deadlineTime)
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("bootstrap has no gameweek 1 deadline"))
                .atZone(ZoneOffset.UTC)
                .getYear();
        return "%d-%02d".formatted(startYear, (startYear + 1) % 100);
    }
}
