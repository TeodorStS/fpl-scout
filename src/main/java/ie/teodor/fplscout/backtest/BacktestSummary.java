package ie.teodor.fplscout.backtest;

import java.util.List;

/**
 * The result of one test, as stored in the repository and served by the API.
 *
 * @param tunedOn     the seasons that decided the model's settings
 * @param testSeason  a season the model had never seen
 * @param picks       players each method picks per position and gameweek
 * @param horizon     the matches over which their points count
 * @param methods     the model and the simple methods, for each position and for all of them ("ALL")
 * @param accuracy    how far the projections of the next match were off, for groups of players
 * @param cleanSheets projected chances of a clean sheet compared with how often there was one
 * @param starts      the same for being in the starting eleven
 * @param flags       whether a flag tells more than the projection does already
 */
public record BacktestSummary(String modelVersion, List<String> tunedOn, String testSeason, int firstGameweek,
        int lastGameweek, int picks, int horizon, List<MethodResult> methods, List<Accuracy> accuracy,
        List<Bucket> cleanSheets, List<Bucket> starts, List<FlagResult> flags) {

    /** A mean and the range in which the true one lies with 95% confidence. */
    public record Interval(double mean, double low, double high) {
    }

    /**
     * @param pointsPerPick   real points of a pick over the horizon
     * @param hitRate         share of the picks that beat the median starter of the same position and price
     * @param value           points above that median
     * @param rankCorrelation how well the method's order of all starters matches the real one; null if it has none
     * @param modelAdvantage  points per pick that the model got more than this method; null for the model
     */
    public record MethodResult(String position, String method, double pointsPerPick, double hitRate, double value,
            Double rankCorrelation, Interval modelAdvantage) {
    }

    /** RMSE punishes big misses more, MAE is the average miss. The other guess is the average of the last five. */
    public record Accuracy(String group, int predictions, double modelRmse, double lastFiveRmse, double modelMae,
            double lastFiveMae, double modelBias) {
    }

    /** Predictions between {@code from} and {@code from} + 0.1. */
    public record Bucket(double from, int predictions, double predicted, double happened) {
    }

    /** @param extraPoints how many points more than projected flagged players got, compared with the others */
    public record FlagResult(String flag, int flagged, Interval extraPoints) {
    }
}
