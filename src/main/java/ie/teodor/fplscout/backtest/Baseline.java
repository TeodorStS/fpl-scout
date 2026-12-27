package ie.teodor.fplscout.backtest;

import java.util.List;
import java.util.Map;
import java.util.function.ToDoubleBiFunction;
import java.util.stream.Collectors;

import ie.teodor.fplscout.domain.PlayerMatchStat;
import ie.teodor.fplscout.domain.PlayerSnapshot;
import ie.teodor.fplscout.scoring.GameweekView;
import ie.teodor.fplscout.scoring.PlayerProjection;

/**
 * Simple ways to choose players. A model that can't beat them is not worth its code. The fourth one, a random
 * starter of a similar price, needs no scores: {@link Metrics} works out its average exactly.
 */
enum Baseline implements PickMethod {

    /** What many managers go by: the average points of the last four matches. */
    FORM((view, player) -> averagePoints(thisSeason(view, player).stream().limit(4).toList())),

    /** The hardest to beat: the average points of all matches the player appeared in. */
    POINTS_PER_GAME((view, player) -> averagePoints(
            thisSeason(view, player).stream().filter(match -> match.minutes() > 0).toList())),

    /** Follows the other managers, who also know who is injured. */
    CROWD((view, player) -> player.transfersInEvent() - player.transfersOutEvent());

    private final ToDoubleBiFunction<GameweekView, PlayerSnapshot> score;

    Baseline(ToDoubleBiFunction<GameweekView, PlayerSnapshot> score) {
        this.score = score;
    }

    @Override
    public Map<Integer, Double> scores(GameweekView view, List<PlayerProjection> players) {
        return players.stream().map(PlayerProjection::player).collect(Collectors.toMap(PlayerSnapshot::playerCode,
                player -> score.applyAsDouble(view, player)));
    }

    /** Newest first. */
    static List<PlayerMatchStat> thisSeason(GameweekView view, PlayerSnapshot player) {
        return view.matchesOf(player.playerCode()).stream()
                .filter(match -> match.season().equals(view.season())).toList();
    }

    static double averagePoints(List<PlayerMatchStat> matches) {
        return matches.stream().mapToInt(PlayerMatchStat::totalPoints).average().orElse(0);
    }
}
