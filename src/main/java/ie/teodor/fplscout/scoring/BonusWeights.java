package ie.teodor.fplscout.scoring;

/**
 * What one position usually earns in bonus points, fitted on past seasons.
 *
 * @param per90      for 90 minutes on the pitch
 * @param cleanSheet for a clean sheet with at least 60 minutes played
 */
public record BonusWeights(double per90, double goal, double assist, double cleanSheet) {

    double bonus(double nineties, double goals, double assists, double cleanSheets) {
        return per90 * nineties + goal * goals + assist * assists + cleanSheet * cleanSheets;
    }
}
