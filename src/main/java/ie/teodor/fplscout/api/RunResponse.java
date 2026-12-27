package ie.teodor.fplscout.api;

import java.math.BigDecimal;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonUnwrapped;

import ie.teodor.fplscout.api.Pick.PlayerInfo;

/**
 * What a final list said and what came of it.
 *
 * @param complete               all matches that the list looked at have been played
 * @param averageProjectedPoints per pick, over all of those matches
 * @param averagePoints          the real points per pick; null until complete, because half a result misleads
 * @param picks                  the best of each position, as many as in the backtest, without players who were
 *                               injured, suspended or doubtful, because the picks page hides them
 */
public record RunResponse(@JsonUnwrapped RunInfo run, boolean complete, BigDecimal averageProjectedPoints,
        BigDecimal averagePoints, List<Outcome> picks) {

    /**
     * @param rank          the place among players of the same position
     * @param matchesPlayed the club's matches so far, also those the player missed
     * @param points        null before the first match; a match that the player missed counts as 0
     */
    public record Outcome(int rank, PlayerInfo player, BigDecimal projectedPoints, int matchesPlayed,
            Integer points) {
    }
}
