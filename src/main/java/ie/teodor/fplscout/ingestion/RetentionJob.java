package ie.teodor.fplscout.ingestion;

import java.time.Clock;
import java.time.Instant;
import java.time.Period;
import java.time.ZoneOffset;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import ie.teodor.fplscout.persistence.IngestionRunRepository;
import ie.teodor.fplscout.persistence.RawResponseRepository;

/** Deletes raw copies and run records once they are too old. Snapshots and match stats are kept. */
@Component
public class RetentionJob {

    private static final Logger log = LoggerFactory.getLogger(RetentionJob.class);

    /** The period stated in CLAUDE.md. */
    private static final Period RETENTION = Period.ofMonths(12);

    private final RawResponseRepository rawResponses;
    private final IngestionRunRepository runs;
    private final Clock clock;

    public RetentionJob(RawResponseRepository rawResponses, IngestionRunRepository runs, Clock clock) {
        this.rawResponses = rawResponses;
        this.runs = runs;
        this.clock = clock;
    }

    public JobResult run() {
        // Through a calendar date, because an Instant does not know how long a month is.
        Instant cutoff = clock.instant().atZone(ZoneOffset.UTC).minus(RETENTION).toInstant();
        int copies = rawResponses.deleteByFetchedAtBefore(cutoff);
        int records = runs.deleteByStartedAtBefore(cutoff);
        if (copies == 0 && records == 0) {
            return JobResult.NOTHING_TO_DO;
        }
        log.info("Deleted {} raw copies and {} run records from before {}", copies, records, cutoff);
        return JobResult.ok(Map.of("rawCopiesDeleted", copies, "runRecordsDeleted", records));
    }
}
