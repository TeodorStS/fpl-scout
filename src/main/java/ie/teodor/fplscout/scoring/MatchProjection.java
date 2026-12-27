package ie.teodor.fplscout.scoring;

/**
 * What to expect of one player in one match.
 *
 * @param difficulty    how hard the match is for an average club
 * @param teamGoals     expected goals of the player's club
 * @param opponentGoals expected goals of the other club
 * @param fixture       1.0 for an average opponent away from home, higher when goals are easier to come by
 * @param cleanSheet    the chance that the club concedes nothing
 * @param goals         the player's expected goals
 * @param defensivePoints the part of the points that comes from defensive contributions
 * @param points        expected FPL points
 */
public record MatchProjection(UpcomingMatch match, Difficulty difficulty, double teamGoals, double opponentGoals, double fixture,
        double cleanSheet, MinutesEstimate minutes, double goals, double assists,
        double defensivePoints, double bonusPoints, double points) {
}
