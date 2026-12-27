package ie.teodor.fplscout.scoring;

import java.util.List;
import java.util.Map;

import ie.teodor.fplscout.domain.Position;

/**
 * One player in a list. Names are not part of it, because the model only knows codes.
 *
 * @param components by the name of the signal; one that is unknown or doesn't fit the position is left out
 */
public record ScoredPlayer(int playerCode, int teamCode, Position position, int priceTenths, double ownershipPct,
        double score, double projectedPoints, Map<String, Component> components, Reason reason,
        List<Upcoming> upcoming) {

    public record Upcoming(int gameweek, int opponentCode, boolean home, Difficulty difficulty) {
    }
}
