package ie.teodor.fplscout.ingestion;

import java.util.Set;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import ie.teodor.fplscout.persistence.MatchStatStore;
import ie.teodor.fplscout.persistence.ReferenceStore;
import ie.teodor.fplscout.persistence.SuppressedPlayers;

/**
 * Keeps deleting while collecting is switched off: old data still expires, and a player who objects is still
 * removed everywhere. While collecting is on, {@link DataCollector} does the same work between its other jobs.
 * It never calls FPL.
 */
@Component
@ConditionalOnProperty(name = "fplscout.archive.enabled", havingValue = "false", matchIfMissing = true)
public class DataCleaner {

    private final JobRunner jobs;
    private final RawCopyCleaner rawCopies;
    private final PlayerRemoval playerRemoval;
    private final RetentionJob retention;
    private final SuppressedPlayers suppressedPlayers;
    private final ReferenceStore references;
    private final MatchStatStore matchStats;

    public DataCleaner(JobRunner jobs, RawCopyCleaner rawCopies, PlayerRemoval playerRemoval, RetentionJob retention,
            SuppressedPlayers suppressedPlayers, ReferenceStore references, MatchStatStore matchStats) {
        this.jobs = jobs;
        this.rawCopies = rawCopies;
        this.playerRemoval = playerRemoval;
        this.retention = retention;
        this.suppressedPlayers = suppressedPlayers;
        this.references = references;
        this.matchStats = matchStats;
    }

    /** Synchronized, so a start-up run and a scheduled run wait for each other instead of overlapping. */
    @EventListener(ApplicationReadyEvent.class)
    @Scheduled(cron = "0 0 9-23 * * *", zone = "UTC")
    public synchronized void clean() {
        jobs.run("Raw copy cleaning", rawCopies::run);
        jobs.run("Player removal", playerRemoval::run);
        jobs.run("Names and matches removal", this::removeNamesAndMatches);
        jobs.run("Retention", retention::run);
    }

    /** The two syncs do this while collecting is on. */
    private JobResult removeNamesAndMatches() {
        Set<Integer> codes = suppressedPlayers.codes();
        references.deletePlayers(codes);
        matchStats.deletePlayers(codes);
        return JobResult.NOTHING_TO_DO;
    }
}
