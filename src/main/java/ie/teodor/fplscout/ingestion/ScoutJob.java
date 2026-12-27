package ie.teodor.fplscout.ingestion;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import ie.teodor.fplscout.domain.FixtureSnapshot;
import ie.teodor.fplscout.domain.GameweekSnapshot;
import ie.teodor.fplscout.fplclient.dto.EventDto;
import ie.teodor.fplscout.persistence.MongoGameweekViews;
import ie.teodor.fplscout.persistence.ScoutRunStore;
import ie.teodor.fplscout.persistence.SnapshotStore;
import ie.teodor.fplscout.persistence.SuppressedPlayers;
import ie.teodor.fplscout.scoring.GameweekView;
import ie.teodor.fplscout.scoring.ModelParameters;
import ie.teodor.fplscout.scoring.PlayerProjection;
import ie.teodor.fplscout.scoring.ScoutModel;
import ie.teodor.fplscout.scoring.ScoutRun;
import ie.teodor.fplscout.scoring.ScoutRun.Type;

/**
 * Makes the lists. The early list comes from the daily data and is replaced whenever something changed.
 * The final list comes from the snapshot before the deadline and is written once. It never calls FPL.
 */
@Component
public class ScoutJob {

    private static final Logger log = LoggerFactory.getLogger(ScoutJob.class);

    /** After that a missing final list is history and not reported any more. */
    private static final Duration REPORT_GAPS_FOR = Duration.ofHours(24);

    private final SnapshotStore snapshots;
    private final RawCopies rawCopies;
    private final SnapshotBuilder builder;
    private final MongoGameweekViews views;
    private final SuppressedPlayers suppressedPlayers;
    private final ScoutRunStore store;
    private final Clock clock;
    private final ScoutModel model = new ScoutModel(ModelParameters.DEFAULT);

    public ScoutJob(SnapshotStore snapshots, RawCopies rawCopies, SnapshotBuilder builder, MongoGameweekViews views,
            SuppressedPlayers suppressedPlayers, ScoutRunStore store, Clock clock) {
        this.snapshots = snapshots;
        this.rawCopies = rawCopies;
        this.builder = builder;
        this.views = views;
        this.suppressedPlayers = suppressedPlayers;
        this.store = store;
        this.clock = clock;
    }

    /** Makes the final list of the newest snapshot if it is missing. Synchronized, because two threads call it. */
    public synchronized JobResult finalList() {
        Optional<FixtureSnapshot> newest = snapshots.newest();
        if (newest.isEmpty() || store.hasFinal(newest.get().season(), newest.get().gameweek())) {
            return JobResult.NOTHING_TO_DO;
        }
        FixtureSnapshot snapshot = newest.get();
        Optional<GameweekView> view = views.load(snapshot.season(), snapshot.gameweek());
        if (view.isEmpty()) {
            return clock.instant().isAfter(snapshot.deadline().plus(REPORT_GAPS_FOR)) ? JobResult.NOTHING_TO_DO
                    : new JobResult(Map.of(), "no final list of gameweek " + snapshot.gameweek());
        }
        List<PlayerProjection> players = project(view.get());
        ScoutRun run = run(view.get(), players, Type.FINAL, snapshot.capturedAt());
        store.insertFinal(run, model.predictions(players, run.generatedAt()));
        if (run.late()) {
            log.warn("The final list of gameweek {} was made after the deadline, so it does not count", run.gameweek());
            return new JobResult(Map.of("players", run.picks().size()),
                    "late final list of gameweek " + run.gameweek());
        }
        return done(run);
    }

    /** Makes the list of the next gameweek from the newest daily copies, unless its final list exists. */
    public synchronized JobResult earlyList() {
        Optional<RawCopies.Newest> copies = rawCopies.newest();
        if (copies.isEmpty()) {
            return JobResult.NOTHING_TO_DO; // The reference sync has already logged this.
        }
        String season = copies.get().season().id();
        Instant now = clock.instant();
        // Between a deadline and the next daily copy, the newest copy is about a gameweek that has begun.
        Optional<EventDto> next = copies.get().bootstrap().events().stream()
                .filter(event -> event.isNext() && event.deadlineTime() != null && event.deadlineTime().isAfter(now))
                .findFirst();
        if (next.isEmpty() || store.hasFinal(season, next.get().id())) {
            return JobResult.NOTHING_TO_DO;
        }
        GameweekSnapshot today = builder.build(copies.get().season(), next.get().id(), copies.get().fetchedAt(),
                copies.get().bootstrap(), copies.get().fixtures());
        Optional<GameweekView> view = views.load(today);
        if (view.isEmpty()) {
            return new JobResult(Map.of(), "no early list of gameweek " + next.get().id());
        }
        ScoutRun run = run(view.get(), project(view.get()), Type.EARLY, copies.get().fetchedAt());
        if (run.saysTheSameAs(store.find(season, run.gameweek(), Type.EARLY).orElse(null))) {
            return JobResult.NOTHING_TO_DO;
        }
        store.replaceEarly(run);
        return done(run);
    }

    private List<PlayerProjection> project(GameweekView view) {
        // They are removed from the stored data too, but a list must be right even if that has just failed.
        Set<Integer> suppressed = suppressedPlayers.codes();
        return model.project(view).stream()
                .filter(player -> !suppressed.contains(player.player().playerCode())).toList();
    }

    private ScoutRun run(GameweekView view, List<PlayerProjection> players, Type type, Instant dataAsOf) {
        return new ScoutRun(view.season(), view.gameweek(), type, model.version(), model.horizonMatches(),
                view.asOf(), clock.instant(), dataAsOf, model.rank(view, players));
    }

    private static JobResult done(ScoutRun run) {
        log.info("{} list of gameweek {} made: {} players", run.type(), run.gameweek(), run.picks().size());
        return JobResult.ok(Map.of("players", run.picks().size()));
    }
}
