package ie.teodor.fplscout.scoring;

import java.time.Instant;

import ie.teodor.fplscout.domain.Position;

/**
 * What a final list expected of one player in one match. It can't be made again after the match, because
 * nobody would believe it, so all of its parts are kept for checking the model.
 *
 * @param gameweek        the gameweek of the list, not of the match
 * @param plays           the chance of playing at all; {@code starts} and {@code reaches60} are chances too
 * @param cleanSheet      the chance that the club concedes nothing
 * @param defensivePoints expected points for defensive contributions
 */
public record Prediction(String season, int gameweek, String modelVersion, Instant generatedAt, int playerCode,
        int teamCode, Position position, int fixtureId, Instant kickoff, int opponentCode, boolean home,
        double starts, double plays, double reaches60, double minutes, double goals, double assists,
        double cleanSheet, double teamGoals, double opponentGoals, double defensivePoints, double bonusPoints,
        double points) {

    static Prediction of(PlayerProjection player, MatchProjection match, String modelVersion, Instant generatedAt) {
        MinutesEstimate time = match.minutes();
        return new Prediction(player.player().season(), player.player().gameweek(), modelVersion, generatedAt,
                player.player().playerCode(), player.player().teamCode(), player.player().position(),
                match.match().fixtureId(), match.match().kickoff(), match.match().opponentCode(),
                match.match().home(), time.starts(), time.plays(), time.reaches60(), time.minutes(), match.goals(),
                match.assists(), match.cleanSheet(), match.teamGoals(), match.opponentGoals(),
                match.defensivePoints(), match.bonusPoints(), match.points());
    }
}
