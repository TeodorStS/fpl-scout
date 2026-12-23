package ie.teodor.fplscout.ingestion;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Runs the archive daily at 09:00 UTC. Exists only when {@code fplscout.archive.enabled=true}. */
@Component
@ConditionalOnProperty("fplscout.archive.enabled")
public class RawArchiveScheduler {

    private final RawArchiveJob job;

    public RawArchiveScheduler(RawArchiveJob job) {
        this.job = job;
    }

    @Scheduled(cron = "0 0 9 * * *", zone = "UTC")
    void archiveDaily() {
        job.run();
    }
}
