package ie.teodor.fplscout.api;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import ie.teodor.fplscout.domain.Position;
import ie.teodor.fplscout.scoring.Difficulty;
import ie.teodor.fplscout.scoring.Reason;

/**
 * One player as the API shows them.
 *
 * @param rank  the place among the players that match the filters
 * @param price in millions
 */
public record Pick(int rank, PlayerInfo player, BigDecimal price, double ownershipPct, BigDecimal score,
        BigDecimal projectedPoints, Map<String, Part> components, Reason reason, List<Match> upcoming) {

    public record PlayerInfo(int code, String name, Club team, Position position) {
    }

    public record Club(String name, String shortName) {
    }

    /** @param percentile how many percent of the likely starters in this position the player is ahead of */
    public record Part(BigDecimal value, int percentile) {
    }

    public record Match(int gameweek, Club opponent, boolean home, Difficulty difficulty) {
    }
}
