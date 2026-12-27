package ie.teodor.fplscout.api;

import java.time.Instant;

import ie.teodor.fplscout.scoring.ScoutRun;

/**
 * Which list an answer comes from.
 *
 * @param late  a final list that was made after the deadline
 * @param stale the data is older than it should be, because fetching has failed
 */
public record RunInfo(String season, int asOfGameweek, ScoutRun.Type type, boolean late, String modelVersion,
        int horizonFixtures, Instant deadline, Instant generatedAt, Instant dataAsOf, boolean stale, String source,
        String disclaimer) {

    private static final String SOURCE = "Calculated by FPL Scout from public Fantasy Premier League data";
    private static final String DISCLAIMER = "Not affiliated with the Premier League. Projections can be wrong.";

    static RunInfo of(ScoutRun run, boolean stale) {
        return new RunInfo(run.season(), run.gameweek(), run.type(), run.type() == ScoutRun.Type.FINAL && run.late(),
                run.modelVersion(), run.horizonMatches(), run.deadline(), run.generatedAt(), run.dataAsOf(), stale,
                SOURCE, DISCLAIMER);
    }
}
