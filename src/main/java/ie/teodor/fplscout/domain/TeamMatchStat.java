package ie.teodor.fplscout.domain;

import java.time.Instant;
import java.util.List;

/**
 * One club's side of one finished match. Goals are the real score; xG is the sum of the players' xG.
 *
 * @param complete false when a player's row may be missing on either side, so the xG may be too low
 */
public record TeamMatchStat(
        String season,
        int teamCode,
        int fixtureId,
        int gameweek,
        Instant kickoff,
        int opponentCode,
        boolean wasHome,
        int goalsFor,
        int goalsAgainst,
        double xGFor,
        double xGAgainst,
        boolean complete
) {

    private static final int STARTERS = 11;

    /**
     * Adds player rows up to the two sides of one match, the home side first. No source gives a club's xG.
     *
     * @param rows          the rows of this match
     * @param everyoneKnown false when a player of one of the clubs was left out on purpose
     */
    public static List<TeamMatchStat> bothSides(Fixture match, List<PlayerMatchStat> rows, boolean everyoneKnown) {
        List<PlayerMatchStat> home = rows.stream().filter(PlayerMatchStat::wasHome).toList();
        List<PlayerMatchStat> away = rows.stream().filter(row -> !row.wasHome()).toList();
        boolean complete = everyoneKnown && accountsFor(home, away, match.homeScore())
                && accountsFor(away, home, match.awayScore());
        return List.of(
                new TeamMatchStat(match.season(), match.homeTeamCode(), match.fplId(), match.gameweek(),
                        match.kickoff(), match.awayTeamCode(), true, match.homeScore(), match.awayScore(), xG(home),
                        xG(away), complete),
                new TeamMatchStat(match.season(), match.awayTeamCode(), match.fplId(), match.gameweek(),
                        match.kickoff(), match.homeTeamCode(), false, match.awayScore(), match.homeScore(), xG(away),
                        xG(home), complete));
    }

    /** All eleven starters are there, and their side's goals plus the opponent's own goals make the score. */
    private static boolean accountsFor(List<PlayerMatchStat> own, List<PlayerMatchStat> opponents, int score) {
        int goals = own.stream().mapToInt(PlayerMatchStat::goals).sum()
                + opponents.stream().mapToInt(PlayerMatchStat::ownGoals).sum();
        return goals == score && own.stream().filter(PlayerMatchStat::started).count() == STARTERS;
    }

    /** Rounded to FPL's two decimals, because adding doubles leaves tails such as 1.2300000000000002. */
    private static double xG(List<PlayerMatchStat> rows) {
        return Math.round(rows.stream().mapToDouble(PlayerMatchStat::xG).sum() * 100) / 100.0;
    }
}
