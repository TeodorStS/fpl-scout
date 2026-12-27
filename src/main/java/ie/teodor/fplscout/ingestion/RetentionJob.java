package ie.teodor.fplscout.ingestion;

import java.time.Clock;
import java.time.Instant;
import java.time.Period;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.TreeMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import ie.teodor.fplscout.persistence.IngestionRunRepository;
import ie.teodor.fplscout.persistence.OldPlayerData;
import ie.teodor.fplscout.persistence.RawResponseRepository;

/** Deletes raw copies, run records and everything else about players once they are too old. */
@Component
public class RetentionJob {

    private static final Logger log = LoggerFactory.getLogger(RetentionJob.class);

    /** The period stated in CLAUDE.md. */
    private static final Period RAW_COPIES = Period.ofMonths(12);

    /** The model needs this season and the last one. Stated in docs/privacy/record-of-processing.md. */
    private static final Period PLAYER_DATA = Period.ofYears(2);

    private final RawResponseRepository rawResponses;
    private final IngestionRunRepository runs;
    private final OldPlayerData playerData;
    private final Clock clock;

    public RetentionJob(RawResponseRepository rawResponses, IngestionRunRepository runs, OldPlayerData playerData,
            Clock clock) {
        this.rawResponses = rawResponses;
        this.runs = runs;
        this.playerData = playerData;
        this.clock = clock;
    }

    public JobResult run() {
        Instant oldCopies = before(RAW_COPIES);
        Map<String, Integer> counts = new TreeMap<>(playerData.deleteBefore(before(PLAYER_DATA)));
        int copies = rawResponses.deleteByFetchedAtBefore(oldCopies);
        int records = runs.deleteByStartedAtBefore(oldCopies);
        if (copies > 0 || records > 0) {
            counts.put("rawCopiesDeleted", copies);
            counts.put("runRecordsDeleted", records);
        }
        if (counts.isEmpty()) {
            return JobResult.NOTHING_TO_DO;
        }
        log.info("Deleted what is too old: {}", counts);
        return JobResult.ok(counts);
    }

    private Instant before(Period period) {
        // Through a calendar date, because an Instant does not know how long a month is.
        return clock.instant().atZone(ZoneOffset.UTC).minus(period).toInstant();
    }
}
