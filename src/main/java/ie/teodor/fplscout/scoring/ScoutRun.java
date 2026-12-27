package ie.teodor.fplscout.scoring;

import java.time.Instant;
import java.util.List;

/**
 * One complete list for one gameweek.
 *
 * @param generatedAt when the model ran
 * @param dataAsOf    when FPL sent the prices and statuses it used
 * @param picks       every player with a score, best first
 */
public record ScoutRun(String season, int gameweek, Type type, String modelVersion, int horizonMatches,
        Instant deadline, Instant generatedAt, Instant dataAsOf, List<ScoredPlayer> picks) {

    public enum Type {
        /** From the daily data, replaced until there is a final list. */
        EARLY,
        /** From the snapshot before the deadline, never replaced. */
        FINAL
    }

    /** A list made after the deadline proves nothing, so it must not count in the track record. */
    public boolean late() {
        return !generatedAt.isBefore(deadline);
    }

    /** Whether the other list says the same, whenever it was made. */
    public boolean saysTheSameAs(ScoutRun other) {
        return other != null && gameweek == other.gameweek && type == other.type && season.equals(other.season)
                && modelVersion.equals(other.modelVersion) && deadline.equals(other.deadline)
                && dataAsOf.equals(other.dataAsOf) && picks.equals(other.picks);
    }
}
