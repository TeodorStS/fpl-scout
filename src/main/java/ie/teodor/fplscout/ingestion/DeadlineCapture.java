package ie.teodor.fplscout.ingestion;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import ie.teodor.fplscout.domain.GameweekSnapshot;
import ie.teodor.fplscout.domain.Season;
import ie.teodor.fplscout.fplclient.FplClient;
import ie.teodor.fplscout.fplclient.FplEndpoint;
import ie.teodor.fplscout.fplclient.dto.BootstrapDto;
import ie.teodor.fplscout.fplclient.dto.EventDto;
import ie.teodor.fplscout.fplclient.dto.FixtureDto;
import ie.teodor.fplscout.persistence.GameweekDocument;
import ie.teodor.fplscout.persistence.RawResponseDocument;
import ie.teodor.fplscout.persistence.RawResponseRepository;
import ie.teodor.fplscout.persistence.SnapshotStore;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Takes the snapshot in the last hour before a deadline and has the final list made from it. Every five minutes it asks the database whether
 * one is due, so a restart loses nothing and a failure is simply tried again. It has its own schedule,
 * because {@link DataCollector} can be busy for a quarter of an hour.
 */
@Component
@ConditionalOnProperty("fplscout.archive.enabled")
public class DeadlineCapture {

    private static final Logger log = LoggerFactory.getLogger(DeadlineCapture.class);

    /** A failure earlier than this is not worth an alert, because there is time to try again. */
    private static final Duration ALERT_WINDOW = Duration.ofMinutes(30);

    private final FplClient client;
    private final RawBodySanitiser sanitiser;
    private final SuppressedPlayerFilter filter;
    private final RawResponseRepository rawResponses;
    private final SeasonResolver seasonResolver;
    private final SnapshotBuilder builder;
    private final SnapshotStore store;
    private final ScoutJob scoutJob;
    private final JobRunner jobs;
    private final AlertClient alerts;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    private boolean alerted;

    public DeadlineCapture(FplClient client, RawBodySanitiser sanitiser, SuppressedPlayerFilter filter,
            RawResponseRepository rawResponses, SeasonResolver seasonResolver, SnapshotBuilder builder,
            SnapshotStore store, ScoutJob scoutJob, JobRunner jobs, AlertClient alerts, JsonMapper jsonMapper,
            Clock clock) {
        this.client = client;
        this.sanitiser = sanitiser;
        this.filter = filter;
        this.rawResponses = rawResponses;
        this.seasonResolver = seasonResolver;
        this.builder = builder;
        this.store = store;
        this.scoutJob = scoutJob;
        this.jobs = jobs;
        this.alerts = alerts;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    @Scheduled(cron = "0 */5 * * * *", zone = "UTC")
    public void check() {
        Instant now = clock.instant();
        Optional<GameweekDocument> next = store.nextDeadline(now, now.plus(SnapshotBuilder.CAPTURE_WINDOW));
        if (next.isEmpty()) {
            return;
        }
        GameweekDocument gameweek = next.get();
        boolean captured = store.isComplete(gameweek.season(), gameweek.number())
                || jobs.run("Deadline capture", () -> capture(gameweek));
        // Its own job, so that a failure is tried again although the snapshot is there.
        boolean listed = captured && jobs.run("Final list", scoutJob::finalList);
        if (listed) {
            if (alerted) {
                alerts.ok();
                alerted = false;
            }
        } else if (!now.isBefore(gameweek.deadline().minus(ALERT_WINDOW))) {
            alerts.fail(captured ? "The final list before the deadline is failing"
                    : "The capture before the deadline is failing");
            alerted = true;
        }
    }

    private JobResult capture(GameweekDocument gameweek) {
        // Both bodies are stored before they are read, so a surprise in their content loses nothing.
        byte[] bootstrapBody = fetch(FplEndpoint.BOOTSTRAP, gameweek);
        byte[] fixturesBody = fetch(FplEndpoint.FIXTURES, gameweek);
        Instant capturedAt = clock.instant();

        BootstrapDto bootstrap = read(bootstrapBody, FplEndpoint.BOOTSTRAP, new TypeReference<>() { });
        List<FixtureDto> fixtures = read(fixturesBody, FplEndpoint.FIXTURES, new TypeReference<>() { });
        Season season = season(bootstrap);
        if (!season.id().equals(gameweek.season()) || !RawCopies.belongTo(season, fixtures)) {
            throw new ReferenceDataException("FPL sent another season than " + gameweek.season());
        }

        Instant deadline = bootstrap.events().stream().filter(event -> event.id() == gameweek.number())
                .map(EventDto::deadlineTime).findFirst().orElse(gameweek.deadline());
        if (!deadline.equals(gameweek.deadline())) {
            log.info("FPL moved the deadline of gameweek {} to {}", gameweek.number(), deadline);
            store.moveDeadline(gameweek, deadline);
            if (deadline.isAfter(capturedAt.plus(SnapshotBuilder.CAPTURE_WINDOW))) {
                return JobResult.NOTHING_TO_DO; // The check finds it again an hour before the new deadline.
            }
        }

        GameweekSnapshot snapshot = builder.build(season, gameweek.number(), capturedAt, bootstrap, fixtures);
        store.save(snapshot);
        log.info("Snapshot of gameweek {} taken before the deadline: {} players, {} matches", gameweek.number(),
                snapshot.players().size(), snapshot.fixtures().matches().size());
        return JobResult.ok(Map.of("players", snapshot.players().size(),
                "matches", snapshot.fixtures().matches().size()));
    }

    /** Fetches, cleans and stores one body. A second try replaces the copy of the first. */
    private byte[] fetch(FplEndpoint endpoint, GameweekDocument gameweek) {
        byte[] body = filter.apply(sanitiser.sanitise(client.fetchRaw(endpoint)), gameweek.season());
        String name = copyName(gameweek.number(), endpoint);
        RawResponseDocument copy = RawResponseDocument.of(name, gameweek.season(), gameweek.number(),
                clock.instant(), body);
        rawResponses.findByEndpointAndFetchedOn(name, copy.fetchedOn()).ifPresent(rawResponses::delete);
        rawResponses.insert(copy);
        return body;
    }

    /** Its own name, because the unique index allows one copy per name and day and the daily copy has the other. */
    static String copyName(int gameweek, FplEndpoint endpoint) {
        return "deadline-" + gameweek + "-" + endpoint.id();
    }

    private Season season(BootstrapDto bootstrap) {
        try {
            return seasonResolver.resolve(bootstrap);
        } catch (IllegalArgumentException e) {
            throw new ReferenceDataException(e.getMessage());
        }
    }

    private <T> T read(byte[] body, FplEndpoint endpoint, TypeReference<T> type) {
        try {
            return jsonMapper.readValue(body, type);
        } catch (JacksonException e) {
            // Jackson messages can quote the body, so the cause is deliberately not attached.
            throw new ReferenceDataException(endpoint.id() + " could not be parsed: " + e.getClass().getSimpleName());
        }
    }
}
