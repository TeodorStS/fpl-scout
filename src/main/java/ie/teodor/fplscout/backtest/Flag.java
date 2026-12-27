package ie.teodor.fplscout.backtest;

import java.util.List;
import java.util.function.ToDoubleFunction;

import ie.teodor.fplscout.domain.PlayerMatchStat;
import ie.teodor.fplscout.domain.ScoringRules;
import ie.teodor.fplscout.domain.TeamMatchStat;
import ie.teodor.fplscout.scoring.GameweekView;
import ie.teodor.fplscout.scoring.MatchProjection;
import ie.teodor.fplscout.scoring.PlayerProjection;
import ie.teodor.fplscout.scoring.TeamRatings;

/**
 * Signs that a player may be about to break out (design document, stage 8). They change nothing in the model.
 * The test shows whether one of them deserves to.
 */
enum Flag {

    /** Started the last three matches after starting fewer than half before. */
    MINUTES_RISING {
        @Override
        boolean isUp(GameweekView view, TeamRatings ratings, PlayerProjection player, List<PlayerMatchStat> matches) {
            if (matches.size() < 6) {
                return false;
            }
            List<PlayerMatchStat> before = matches.subList(3, matches.size());
            return matches.subList(0, 3).stream().allMatch(PlayerMatchStat::started)
                    && before.stream().filter(PlayerMatchStat::started).count() * 2 < before.size();
        }
    },

    /** Had the chances for at least three points more than the goals and assists of the last six matches gave. */
    UNDERLYING_AHEAD {
        @Override
        boolean isUp(GameweekView view, TeamRatings ratings, PlayerProjection player, List<PlayerMatchStat> matches) {
            ScoringRules rules = view.rules();
            int goal = rules.goal().get(player.player().position());
            List<PlayerMatchStat> recent = matches.stream().limit(6).toList();
            return goal * (sum(recent, PlayerMatchStat::xG) - sum(recent, PlayerMatchStat::goals))
                    + rules.assist() * (sum(recent, PlayerMatchStat::xA) - sum(recent, PlayerMatchStat::assists)) >= 3;
        }
    },

    /** xG and xA per 90 minutes over the last four matches are half as high again as over the season. */
    FORM_ABOVE_SEASON {
        @Override
        boolean isUp(GameweekView view, TeamRatings ratings, PlayerProjection player, List<PlayerMatchStat> matches) {
            List<PlayerMatchStat> recent = matches.stream().limit(4).toList();
            double minutes = sum(recent, PlayerMatchStat::minutes);
            double now = sum(recent, match -> match.xG() + match.xA()) / minutes;
            double season = sum(matches, match -> match.xG() + match.xA()) / sum(matches, PlayerMatchStat::minutes);
            return minutes >= 180 && now * 90 >= 0.2 && now >= 1.5 * season;
        }
    },

    /** The club is expected to score 0.3 goals more per match than its last four matches gave reason to expect. */
    FIXTURE_SWING {
        @Override
        boolean isUp(GameweekView view, TeamRatings ratings, PlayerProjection player, List<PlayerMatchStat> matches) {
            int team = player.player().teamCode();
            double before = view.teamMatches().stream().filter(match -> match.teamCode() == team)
                    .sorted((one, other) -> other.kickoff().compareTo(one.kickoff())).limit(4)
                    .mapToDouble(match -> expected(ratings, match)).average().orElse(0);
            double ahead = player.matches().stream().mapToDouble(MatchProjection::teamGoals).average().orElse(0);
            return ahead - before >= 0.3;
        }
    },

    /** Fewer than ten percent of the managers own the player. */
    LOW_OWNED {
        @Override
        boolean isUp(GameweekView view, TeamRatings ratings, PlayerProjection player, List<PlayerMatchStat> matches) {
            return player.player().ownershipPct() < 10;
        }
    };

    /** @param matches this season's, newest first */
    abstract boolean isUp(GameweekView view, TeamRatings ratings, PlayerProjection player,
            List<PlayerMatchStat> matches);

    private static double expected(TeamRatings ratings, TeamMatchStat match) {
        return ratings.expectedGoals(match.teamCode(), match.opponentCode(), match.wasHome());
    }

    private static double sum(List<PlayerMatchStat> matches, ToDoubleFunction<PlayerMatchStat> of) {
        return matches.stream().mapToDouble(of).sum();
    }
}
