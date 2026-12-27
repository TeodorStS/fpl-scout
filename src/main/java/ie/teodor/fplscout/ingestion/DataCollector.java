package ie.teodor.fplscout.ingestion;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Decides when to collect: once at start-up, then every hour from 09:00 UTC to the end of the UTC
 * day. The archive fetches only what today is missing, so the later runs normally don't call FPL.
 * Match stats call it only when a gameweek has been completed or a total is wrong.
 * Exists only when {@code fplscout.archive.enabled=true}.
 */
@Component
@ConditionalOnProperty("fplscout.archive.enabled")
public class DataCollector {

    private static final LocalTime DAILY_FETCH = LocalTime.of(9, 0);

    private final JobRunner jobs;
    private final RawCopyCleaner rawCopies;
    private final PlayerRemoval playerRemoval;
    private final RawArchiveJob archive;
    private final ReferenceSync referenceSync;
    private final SnapshotRebuild snapshotRebuild;
    private final MatchStatSync matchStatSync;
    private final ScoutJob scoutJob;
    private final RetentionJob retention;
    private final AlertClient alerts;
    private final Clock clock;

    /** The day of the last good report to the alert service. A restart reports again, which does no harm. */
    private LocalDate reportedOn;

    public DataCollector(JobRunner jobs, RawCopyCleaner rawCopies, PlayerRemoval playerRemoval, RawArchiveJob archive,
            ReferenceSync referenceSync, SnapshotRebuild snapshotRebuild, MatchStatSync matchStatSync,
            ScoutJob scoutJob, RetentionJob retention, AlertClient alerts, Clock clock) {
        this.jobs = jobs;
        this.rawCopies = rawCopies;
        this.playerRemoval = playerRemoval;
        this.archive = archive;
        this.referenceSync = referenceSync;
        this.snapshotRebuild = snapshotRebuild;
        this.matchStatSync = matchStatSync;
        this.scoutJob = scoutJob;
        this.retention = retention;
        this.alerts = alerts;
        this.clock = clock;
    }

    /**
     * Synchronized, so a start-up run and a scheduled run wait for each other instead of overlapping.
     * No job throws, because an exception at start-up would stop the app.
     */
    @EventListener(ApplicationReadyEvent.class)
    @Scheduled(cron = "0 0 9-23 * * *", zone = "UTC")
    public synchronized void collect() {
        ZonedDateTime now = clock.instant().atZone(ZoneOffset.UTC);
        jobs.run("Raw copy cleaning", rawCopies::run);
        // Early, so that a removal waits for nothing and the later jobs read cleaned copies.
        jobs.run("Player removal", playerRemoval::run);
        boolean archivedToday = !now.toLocalTime().isBefore(DAILY_FETCH) && jobs.run("Archive", archive::run);
        // Always, even when nothing was fetched: it repairs an interrupted sync and applies new suppressions.
        jobs.run("Reference sync", referenceSync::run);
        boolean snapshotsComplete = jobs.run("Snapshots", snapshotRebuild::run);
        report(now.toLocalDate(), archivedToday, snapshotsComplete);
        // After the report, because the first run takes a quarter of an hour.
        jobs.run("Match stats", matchStatSync::run);
        // After the match stats, which the lists are made from.
        if (!jobs.run("Final list", scoutJob::finalList)) {
            alerts.fail("A final list is late or missing");
        }
        jobs.run("Early list", scoutJob::earlyList);
        jobs.run("Retention", retention::run);
    }

    /** One good report a day. If none arrives, the alert service sends an email by itself. */
    private void report(LocalDate today, boolean archivedToday, boolean snapshotsComplete) {
        if (!snapshotsComplete) {
            alerts.fail("A gameweek has no snapshot");
        } else if (archivedToday && !today.equals(reportedOn)) {
            alerts.ok();
            reportedOn = today;
        }
    }
}
