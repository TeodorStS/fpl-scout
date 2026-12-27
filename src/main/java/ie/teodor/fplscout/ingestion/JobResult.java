package ie.teodor.fplscout.ingestion;

import java.util.Map;

/**
 * What a job did.
 *
 * @param counts  how many of what; empty when there was nothing to do
 * @param problem what went wrong although the job carried on, without FPL's text; null if nothing did
 */
public record JobResult(Map<String, Integer> counts, String problem) {

    static final JobResult NOTHING_TO_DO = new JobResult(Map.of(), null);

    static JobResult ok(Map<String, Integer> counts) {
        return new JobResult(counts, null);
    }
}
