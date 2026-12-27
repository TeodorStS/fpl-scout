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

    /** Expected goals of a club in one match. A club without matches, such as code 0, counts as average. */
    public double expectedGoals(int teamCode, int opponentCode, boolean home) {
        return averageGoals * attack.getOrDefault(teamCode, 1.0) * defence.getOrDefault(opponentCode, 1.0)
                * (home ? homeFactor : 1);
    }
}
