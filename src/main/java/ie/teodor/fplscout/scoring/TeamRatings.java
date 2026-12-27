package ie.teodor.fplscout.scoring;

import java.util.Map;

/**
 * How strong every club is. 1.0 is average. A higher attack is better, a higher defence rating is worse,
 * because it is what the club lets the others create.
 *
 * @param averageGoals what an average away side creates against an average defence
 * @param homeFactor   how many times more the home side creates
 */
public record TeamRatings(double averageGoals, double homeFactor, Map<Integer, Double> attack,
        Map<Integer, Double> defence) {

    /** Not a real club code, so both of its ratings are 1. */
    static final int AVERAGE = 0;

    /** Expected goals of a club in one match. A club without matches counts as average. */
    public double expectedGoals(int teamCode, int opponentCode, boolean home) {
        return averageGoals * attack.getOrDefault(teamCode, 1.0) * defence.getOrDefault(opponentCode, 1.0)
                * (home ? homeFactor : 1);
    }

    /** What an average opponent creates against this club, over as many home as away matches. */
    double usualOpponentGoals(int teamCode) {
        return (expectedGoals(AVERAGE, teamCode, true) + expectedGoals(AVERAGE, teamCode, false)) / 2;
    }

    /** How a match against this opponent looks for an average club. */
    Difficulty difficulty(int opponentCode, boolean home, double clearDifference) {
        double margin = expectedGoals(AVERAGE, opponentCode, home) - expectedGoals(opponentCode, AVERAGE, !home);
        return margin > clearDifference ? Difficulty.EASIER
                : margin < -clearDifference ? Difficulty.HARDER : Difficulty.AVERAGE;
    }
}
