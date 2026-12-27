package ie.teodor.fplscout.backtest;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import ie.teodor.fplscout.scoring.MatchProjection;
import ie.teodor.fplscout.scoring.ModelParameters;
import ie.teodor.fplscout.scoring.PlayerProjection;

/** The final exam: the finished model on a season that had no part in making it. */
public class SeasonTest {

    private final String season;
    private final List<Moment> moments;
    private final Metrics metrics;

    /** @throws IllegalArgumentException if the model was tuned on this season, because then the test is worthless */
    public SeasonTest(ModelParameters parameters, ArchiveSeason season, ArchiveSeason before) {
        if (parameters.tunedOn().contains(season.id())) {
            throw new IllegalArgumentException("The model was tuned on " + season.id());
        }
        this.season = season.id();
        this.moments = new Backtest(parameters).replay(season, before);
        this.metrics = new Metrics(parameters, moments);
    }

    public BacktestSummary summary() {
        return metrics.summary(season);
    }

    /** Every projection of a next match as a CSV file. */
    public List<String> predictions() {
        List<String> lines = new ArrayList<>();
        lines.add("gameweek,player,position,fixture,starts,minutes,goals,assists,cleanSheet,points");
        for (Moment moment : moments) {
            for (PlayerProjection player : moment.players()) {
                MatchProjection next = player.matches().get(0);
                lines.add(String.format(Locale.ROOT, "%d,%d,%s,%d,%.3f,%.1f,%.3f,%.3f,%.3f,%.2f",
                        moment.view().gameweek(), player.player().playerCode(), player.player().position(),
                        next.match().fixtureId(), next.minutes().starts(), next.minutes().minutes(), next.goals(),
                        next.assists(), next.cleanSheet(), next.points()));
            }
        }
        return lines;
    }
}
