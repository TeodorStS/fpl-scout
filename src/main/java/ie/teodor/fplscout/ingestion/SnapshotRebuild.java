package ie.teodor.fplscout.ingestion;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import ie.teodor.fplscout.domain.GameweekSnapshot;
import ie.teodor.fplscout.domain.Season;
import ie.teodor.fplscout.fplclient.dto.EventDto;
import ie.teodor.fplscout.persistence.SnapshotStore;

/**
 * Makes the snapshots that were not taken before their deadline, from the newest raw copy that was fetched
 * before it. It never calls FPL.
 */
@Component
public class SnapshotRebuild {

    private static final Logger log = LoggerFactory.getLogger(SnapshotRebuild.class);

    /** A gap older than this is known already, or is from before the project started. */
    private static final Duration REPORT_GAPS_FOR = Duration.ofHours(24);

    private final RawCopies rawCopies;
    private final SnapshotBuilder builder;
    private final SnapshotStore store;
    private final Clock clock;

    public SnapshotRebuild(RawCopies rawCopies, SnapshotBuilder builder, SnapshotStore store, Clock clock) {
        this.rawCopies = rawCopies;
        this.builder = builder;
        this.store = store;
        this.clock = clock;
    }

    public JobResult run() {
        Optional<RawCopies.Newest> newest = rawCopies.newest();
        if (newest.isEmpty()) {
            return JobResult.NOTHING_TO_DO; // The reference sync has already logged this.
        }
        Instant now = clock.instant();
        Season season = newest.get().season();
        Set<Integer> complete = store.completeGameweeks(season.id());
        List<EventDto> gameweeks = newest.get().bootstrap().events().stream()
                .filter(event -> event.deadlineTime() != null && !event.deadlineTime().isAfter(now))
                .sorted(Comparator.comparing(EventDto::deadlineTime)).toList();

        int rebuilt = 0;
        List<Integer> missing = new ArrayList<>();
        // Copies from before the previous deadline are about another gameweek. Gameweek 1 has no previous one.
        Instant previousDeadline = season.gw1Deadline().minus(Duration.ofDays(14));
        for (EventDto gameweek : gameweeks) {
            if (!complete.contains(gameweek.id())) {
                if (rebuild(season, gameweek, previousDeadline)) {
                    rebuilt++;
                } else if (gameweek.deadlineTime().isAfter(now.minus(REPORT_GAPS_FOR))) {
                    missing.add(gameweek.id());
                }
            }
            previousDeadline = gameweek.deadlineTime();
        }
        Map<String, Integer> counts = rebuilt == 0 ? Map.of() : Map.of("gameweeksRebuilt", rebuilt);
        if (!missing.isEmpty()) {
            log.error("There is no snapshot of gameweek {}, and no raw copy to make it from", missing);
            return new JobResult(counts, "no snapshot of gameweek " + missing);
        }
        return JobResult.ok(counts);
    }

    private boolean rebuild(Season season, EventDto gameweek, Instant previousDeadline) {
        Optional<RawCopies.Newest> copy = rawCopies.newestBefore(season, gameweek, previousDeadline);
        if (copy.isEmpty()) {
            return false;
        }
        GameweekSnapshot snapshot;
        try {
            snapshot = builder.build(season, gameweek.id(), copy.get().fetchedAt(), copy.get().bootstrap(),
                    copy.get().fixtures());
        } catch (ReferenceDataException e) {
            // One bad copy must not hold up the other gameweeks.
            log.warn("No snapshot of gameweek {} from the copy of {}: {}", gameweek.id(), copy.get().fetchedAt(),
                    e.getMessage());
            return false;
        }
        store.save(snapshot);
        log.info("Snapshot of gameweek {} made from the copy of {}: {} players, {} matches", gameweek.id(),
                copy.get().fetchedAt(), snapshot.players().size(), snapshot.fixtures().matches().size());
        return true;
    }
}
