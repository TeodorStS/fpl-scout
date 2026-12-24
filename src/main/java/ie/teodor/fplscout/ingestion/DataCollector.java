package ie.teodor.fplscout.ingestion;

import java.time.Clock;
import java.time.LocalTime;
import java.time.ZoneOffset;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import ie.teodor.fplscout.fplclient.FplClientException;

/**
 * Decides when to collect: once at start-up, then every hour from 09:00 UTC to the end of the UTC
 * day. The archive fetches only what today is missing, so the later runs normally don't call FPL.
 * Match stats call it only when a gameweek has been completed or a total is wrong.
 * Exists only when {@code fplscout.archive.enabled=true}.
 */
@Component
@ConditionalOnProperty("fplscout.archive.enabled")
public class DataCollector {

    private static final Logger log = LoggerFactory.getLogger(DataCollector.class);

    private static final LocalTime DAILY_FETCH = LocalTime.of(9, 0);

    private final RawArchiveJob archive;
    private final ReferenceSync referenceSync;
    private final MatchStatSync matchStatSync;
    private final Clock clock;

    public DataCollector(RawArchiveJob archive, ReferenceSync referenceSync,
            MatchStatSync matchStatSync, Clock clock) {
        this.archive = archive;
        this.referenceSync = referenceSync;
        this.matchStatSync = matchStatSync;
        this.clock = clock;
    }

    /**
     * Synchronized, so a start-up run and a scheduled run wait for each other instead of overlapping.
     * It never throws, because an exception at start-up would stop the app.
     */
    @EventListener(ApplicationReadyEvent.class)
    @Scheduled(cron = "0 0 9-23 * * *", zone = "UTC")
    public synchronized void collect() {
        if (!clock.instant().atZone(ZoneOffset.UTC).toLocalTime().isBefore(DAILY_FETCH)) {
            attempt("Archive", archive::run);
        }
        // Always, even when nothing was fetched: it repairs an interrupted sync and applies new suppressions.
        attempt("Reference sync", referenceSync::run);
        attempt("Match stats", matchStatSync::run);
    }

    private static void attempt(String step, Runnable work) {
        try {
            work.run();
        } catch (ReferenceDataException | FplClientException e) {
            log.error("{} failed: {}", step, e.getMessage());
        } catch (RuntimeException e) {
            // Unexpected: log the type only, since a message could quote FPL's data.
            log.error("{} failed: {}", step, e.getClass().getName());
        }
    }
}
