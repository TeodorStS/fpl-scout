package ie.teodor.fplscout.ingestion;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import ie.teodor.fplscout.fplclient.FplClientException;
import ie.teodor.fplscout.ingestion.RawBodySanitiser.UnusableBodyException;
import ie.teodor.fplscout.persistence.IngestionRunDocument;
import ie.teodor.fplscout.persistence.IngestionRunDocument.Status;
import ie.teodor.fplscout.persistence.IngestionRunRepository;

/**
 * Runs a job, writes the outcome to {@code ingestion_runs} and never throws. A run that found nothing to
 * do is not written down, because most hourly runs are like that.
 */
@Component
public class JobRunner {

    private static final Logger log = LoggerFactory.getLogger(JobRunner.class);

    private final IngestionRunRepository runs;
    private final Clock clock;

    public JobRunner(IngestionRunRepository runs, Clock clock) {
        this.runs = runs;
        this.clock = clock;
    }

    /** Returns whether the job finished without a problem. */
    public boolean run(String job, Supplier<JobResult> work) {
        Instant startedAt = clock.instant();
        JobResult result;
        try {
            result = work.get();
        } catch (ReferenceDataException | FplClientException | UnusableBodyException e) {
            result = failed(job, e.getMessage());
        } catch (RuntimeException e) {
            // Unexpected: keep the type only, since a message could quote FPL's data.
            result = failed(job, e.getClass().getName());
        }
        boolean ok = result.problem() == null;
        if (!ok || !result.counts().isEmpty()) {
            record(new IngestionRunDocument(null, job, startedAt, clock.instant(), ok ? Status.OK : Status.FAILED,
                    result.counts(), result.problem()));
        }
        return ok;
    }

    private static JobResult failed(String job, String problem) {
        log.error("{} failed: {}", job, problem);
        return new JobResult(Map.of(), problem);
    }

    private void record(IngestionRunDocument run) {
        try {
            runs.insert(run);
        } catch (RuntimeException e) {
            log.error("The {} run could not be written down: {}", run.job(), e.getClass().getName());
        }
    }
}
