package ie.teodor.fplscout.scoring;

import java.util.List;

import ie.teodor.fplscout.domain.PlayerSnapshot;

/**
 * One player's next matches.
 *
 * @param whenFit           the minutes of an average coming match if nothing is wrong with the player
 * @param matchesConsidered how many past matches the estimate of the minutes is based on
 */
public record PlayerProjection(PlayerSnapshot player, MinutesEstimate whenFit, int matchesConsidered,
        PlayerRates rates, List<MatchProjection> matches) {

    /** Expected points over all of them. A club that plays twice in a gameweek simply has two entries. */
    public double points() {
        return matches.stream().mapToDouble(MatchProjection::points).sum();
    }

    /** Expected share of the possible minutes, today's fitness included. */
    public double minutesShare() {
        return matches.stream().mapToDouble(match -> match.minutes().minutes() / 90).average().orElse(0);
    }
}
