package ie.teodor.fplscout.backtest;

import java.util.List;
import java.util.Map;

import ie.teodor.fplscout.domain.PlayerMatchStat;
import ie.teodor.fplscout.domain.TeamMatchStat;
import ie.teodor.fplscout.scoring.GameweekView;
import ie.teodor.fplscout.scoring.PlayerProjection;

/**
 * One deadline of the replay: what the model expected and what happened afterwards.
 *
 * @param players  everybody with enough matches to be judged
 * @param starters those expected to play at least half of the time; every method picks from them
 * @param future   by player code, the player's next matches as they really went, soonest first
 * @param results  by club code, the real result of the club's next match
 */
record Moment(GameweekView view, List<PlayerProjection> players, List<PlayerProjection> starters,
        Map<Integer, List<PlayerMatchStat>> future, Map<Integer, TeamMatchStat> results) {

    /** Real points over the next matches. A player who has left the league gets none. */
    double pointsOf(PlayerProjection player) {
        return future.getOrDefault(player.player().playerCode(), List.of()).stream()
                .mapToInt(PlayerMatchStat::totalPoints).sum();
    }
}
