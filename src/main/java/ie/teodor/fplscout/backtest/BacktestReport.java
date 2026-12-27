package ie.teodor.fplscout.backtest;

import java.util.Locale;

import ie.teodor.fplscout.backtest.BacktestSummary.Interval;

/** A summary as text for the console. */
public final class BacktestReport {

    private BacktestReport() {
    }

    public static String of(BacktestSummary summary) {
        StringBuilder text = new StringBuilder();
        line(text, "Model %s on %s, gameweeks %d to %d, tuned on %s", summary.modelVersion(), summary.testSeason(),
                summary.firstGameweek(), summary.lastGameweek(),
                summary.tunedOn().isEmpty() ? "nothing" : String.join(", ", summary.tunedOn()));
        line(text, "");
        line(text, "Best %d per position, real points over the next %d matches", summary.picks(), summary.horizon());
        line(text, "%-4s %-16s %7s %5s %6s %6s  %s", "", "", "points", "hits", "value", "order",
                "model is ahead by (95% range)");
        summary.methods().forEach(result -> line(text, "%-4s %-16s %7.2f %4.0f%% %+6.2f %6s  %s", result.position(),
                result.method(), result.pointsPerPick(), 100 * result.hitRate(), result.value(),
                result.rankCorrelation() == null ? "" : format("%.2f", result.rankCorrelation()),
                result.modelAdvantage() == null ? "" : range(result.modelAdvantage())));
        line(text, "");
        line(text, "Next match only: how far off (RMSE and average miss), model / last five matches");
        summary.accuracy().forEach(group -> line(text, "%-24s %6d  %.2f / %.2f   %.2f / %.2f   bias %+.2f",
                group.group(), group.predictions(), group.modelRmse(), group.lastFiveRmse(), group.modelMae(),
                group.lastFiveMae(), group.modelBias()));
        line(text, "");
        line(text, "Chance of a clean sheet: projected, happened");
        summary.cleanSheets().forEach(bucket -> line(text, bucket));
        line(text, "Chance of starting: projected, happened");
        summary.starts().forEach(bucket -> line(text, bucket));
        line(text, "");
        line(text, "Flags: points above the projection, compared with players without the flag (95% range)");
        summary.flags().forEach(flag -> line(text, "%-18s %5d  %s", flag.flag(), flag.flagged(),
                range(flag.extraPoints())));
        return text.toString();
    }

    private static void line(StringBuilder text, BacktestSummary.Bucket bucket) {
        line(text, "%3.0f%% to %3.0f%% %6d  %3.0f%%  %3.0f%%", 100 * bucket.from(), 100 * bucket.from() + 10,
                bucket.predictions(), 100 * bucket.predicted(), 100 * bucket.happened());
    }

    private static String range(Interval interval) {
        return format("%+.2f (%+.2f to %+.2f)", interval.mean(), interval.low(), interval.high());
    }

    private static void line(StringBuilder text, String pattern, Object... values) {
        text.append(values.length == 0 ? pattern : format(pattern, values)).append('\n');
    }

    private static String format(String pattern, Object... values) {
        return String.format(Locale.ROOT, pattern, values);
    }
}
