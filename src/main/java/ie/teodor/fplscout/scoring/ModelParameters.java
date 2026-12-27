package ie.teodor.fplscout.scoring;

import java.util.List;
import java.util.Map;

import ie.teodor.fplscout.domain.Position;

/**
 * Every number of the model that is a choice and not a rule of the game. The defaults were
 * tuned on past seasons with {@code backtest.Tuner}. A changed value needs a new version.
 *
 * @param xgShare             how much xG counts for team strength; goals get the rest
 * @param halfLifeDays        a match this old counts half as much as one today
 * @param lastSeasonWeight    how much a match of the season before counts, on top of its age
 * @param teamPriorMatches    average matches added to every club, so few matches can't give extreme ratings
 * @param defaultTeamGoals    goals per club and match, used until there are enough matches
 * @param defaultHomeFactor   how many times more goals the home side is expected to score, used the same way
 * @param leaguePriorMatches  how many matches those two defaults are worth
 * @param startMatches        how many of the player's last matches decide the chance of starting
 * @param startDecay          weight of each match compared with the one after it
 * @param startPrior          evidence, in matches, given to the average player of the position
 * @param minutesPrior        the same for minutes, the 60-minute mark and coming on as a substitute
 * @param ratePriorNineties   full matches' worth of evidence given to the average of position and price
 * @param priceBandTenths     players within this price difference are compared
 * @param doubtFade           how much of a fitness doubt is left one gameweek later
 * @param ownGoalShare        share of goals that no player of the club scores
 * @param likelyStarter       share of 90 expected minutes from which a player belongs to the comparison group
 * @param minimumMatches      matches needed before a signal about the player has a value
 * @param horizonMatches      how many coming matches a list looks at
 * @param projectionWeight    share of the projected points in the score
 * @param valueWeight         share of the value for the price
 * @param momentumWeight      share of the transfer momentum
 * @param clearDifference     goals by which a match must favour one side before it counts as easier or harder
 * @param bonusWeights        what earns bonus points; a position without weights uses each player's own rate
 * @param corrections         for positions that came out too high or too low; the others stay as they are
 * @param tunedOn             the seasons that decided these values, so none of them can test the model
 */
public record ModelParameters(
        String version,
        double xgShare,
        double halfLifeDays,
        double lastSeasonWeight,
        double teamPriorMatches,
        double defaultTeamGoals,
        double defaultHomeFactor,
        double leaguePriorMatches,
        int startMatches,
        double startDecay,
        double startPrior,
        double minutesPrior,
        double ratePriorNineties,
        int priceBandTenths,
        double doubtFade,
        double ownGoalShare,
        double likelyStarter,
        int minimumMatches,
        int horizonMatches,
        double projectionWeight,
        double valueWeight,
        double momentumWeight,
        double clearDifference,
        Map<Position, BonusWeights> bonusWeights,
        Map<Position, Correction> corrections,
        List<String> tunedOn
) {

    public static final ModelParameters DEFAULT = new ModelParameters("v2.1", 1.0, 120, 1, 3, 1.4, 1.15, 20, 12, 0.7,
            0.3, 2, 3, 5, 0.5, 0.03, 0.5, 3, 4, 0.70, 0.25, 0.05, 0.4, Map.of(),
            Map.of(Position.GKP, new Correction(0.298, 0.806), Position.DEF, new Correction(-0.037, 0.906),
                    Position.MID, new Correction(-0.414, 1.11), Position.FWD, new Correction(0.273, 0.916)),
            List.of("2022-23", "2023-24", "2024-25"));

    /** How much a match counts, between 0 and 1. */
    double weight(double daysAgo, boolean thisSeason) {
        return Math.pow(0.5, daysAgo / halfLifeDays) * (thisSeason ? 1 : lastSeasonWeight);
    }

    double corrected(Position position, double plays, double points) {
        Correction correction = corrections.get(position);
        return correction == null ? points : correction.apply(plays, points);
    }
}
