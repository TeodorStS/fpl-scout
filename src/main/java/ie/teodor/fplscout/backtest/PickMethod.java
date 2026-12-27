package ie.teodor.fplscout.backtest;

import java.util.List;
import java.util.Map;

import ie.teodor.fplscout.scoring.GameweekView;
import ie.teodor.fplscout.scoring.ModelParameters;
import ie.teodor.fplscout.scoring.PlayerProjection;
import ie.teodor.fplscout.scoring.ScoredPlayer;
import ie.teodor.fplscout.scoring.ScoutModel;

import static java.util.stream.Collectors.toMap;

/** A way to choose players. It is only given what was known at the deadline. */
interface PickMethod {

    String name();

    /** A score by player code; higher is better. Players may be missing if the method can't judge them. */
    Map<Integer, Double> scores(GameweekView view, List<PlayerProjection> players);

    /** The real model, exactly as the live app uses it. */
    static PickMethod model(ModelParameters parameters) {
        ScoutModel model = new ScoutModel(parameters);
        return new PickMethod() {
            @Override
            public String name() {
                return "MODEL";
            }

            @Override
            public Map<Integer, Double> scores(GameweekView view, List<PlayerProjection> players) {
                return model.rank(view, players).stream()
                        .collect(toMap(ScoredPlayer::playerCode, ScoredPlayer::score));
            }
        };
    }
}
