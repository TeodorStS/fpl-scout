package ie.teodor.fplscout.ingestion;

import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Component;

import ie.teodor.fplscout.domain.PlayerMatchStat;
import ie.teodor.fplscout.domain.TeamMatchStat;
import ie.teodor.fplscout.fplclient.dto.FixtureDto;

/** Adds player rows up to club totals. FPL gives no club xG, so this is the only source of it. */
@Component
public class TeamMatchStatCalculator {

    private static final int STARTERS = 11;

    /** @param rows every stored player row of the gameweek */
    List<TeamMatchStat> calculate(SeasonState state, int gameweek, List<PlayerMatchStat> rows) {
        List<TeamMatchStat> result = new ArrayList<>();
        for (FixtureDto fixture : state.fixturesOf(gameweek)) {
            int homeCode = state.teamCode(fixture.homeTeamId());
            int awayCode = state.teamCode(fixture.awayTeamId());
            List<PlayerMatchStat> home = rowsOf(rows, fixture, homeCode);
            List<PlayerMatchStat> away = rowsOf(rows, fixture, awayCode);
            boolean complete = !state.hasSuppressedPlayer(homeCode) && !state.hasSuppressedPlayer(awayCode)
                    && accountsFor(home, away, fixture.homeScore())
                    && accountsFor(away, home, fixture.awayScore());
            result.add(new TeamMatchStat(state.season.id(), homeCode, fixture.id(), gameweek, fixture.kickoffTime(),
                    awayCode, true, fixture.homeScore(), fixture.awayScore(), xG(home), xG(away), complete));
            result.add(new TeamMatchStat(state.season.id(), awayCode, fixture.id(), gameweek, fixture.kickoffTime(),
                    homeCode, false, fixture.awayScore(), fixture.homeScore(), xG(away), xG(home), complete));
        }
        return result;
    }

    /** All eleven starters are there, and their side's goals plus the opponent's own goals make the score. */
    private static boolean accountsFor(List<PlayerMatchStat> own, List<PlayerMatchStat> opponents, int score) {
        int goals = own.stream().mapToInt(PlayerMatchStat::goals).sum()
                + opponents.stream().mapToInt(PlayerMatchStat::ownGoals).sum();
        return goals == score && own.stream().filter(PlayerMatchStat::started).count() == STARTERS;
    }

    private static List<PlayerMatchStat> rowsOf(List<PlayerMatchStat> rows, FixtureDto fixture, int teamCode) {
        return rows.stream().filter(row -> row.fixtureId() == fixture.id() && row.teamCode() == teamCode).toList();
    }

    /** Rounded to FPL's two decimals, because adding doubles leaves tails such as 1.2300000000000002. */
    private static double xG(List<PlayerMatchStat> rows) {
        return Math.round(rows.stream().mapToDouble(PlayerMatchStat::xG).sum() * 100) / 100.0;
    }
}
