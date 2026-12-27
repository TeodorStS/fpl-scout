package ie.teodor.fplscout.ingestion;

import org.springframework.stereotype.Component;

import ie.teodor.fplscout.domain.PlayerMatchStat;
import ie.teodor.fplscout.fplclient.dto.FixtureDto;
import ie.teodor.fplscout.fplclient.dto.MatchStatsDto;

/** Turns FPL's numbers for one player in one match into our row. Text becomes numbers here. */
@Component
public class MatchStatMapper {

    /** @param home whether the player's club was at home; his club follows from this, even after a transfer */
    PlayerMatchStat map(SeasonState state, int playerCode, FixtureDto fixture, boolean home, MatchStatsDto stats) {
        String row = "player code " + playerCode + " in fixture " + fixture.id();
        int homeCode = state.teamCode(fixture.homeTeamId());
        int awayCode = state.teamCode(fixture.awayTeamId());
        return new PlayerMatchStat(state.season.id(), playerCode, fixture.id(), fixture.gameweek(),
                fixture.kickoffTime(), home ? homeCode : awayCode, home ? awayCode : homeCode, home,
                stats.minutes(), stats.starts() > 0, stats.goalsScored(), stats.assists(),
                number(stats.expectedGoals(), row, "expected_goals"),
                number(stats.expectedAssists(), row, "expected_assists"),
                number(stats.expectedGoalsConceded(), row, "expected_goals_conceded"),
                stats.cleanSheets() > 0, stats.goalsConceded(), stats.ownGoals(), stats.penaltiesSaved(),
                stats.penaltiesMissed(), stats.yellowCards(), stats.redCards(), stats.saves(), stats.bonus(),
                stats.bps(), number(stats.influence(), row, "influence"),
                number(stats.creativity(), row, "creativity"), number(stats.threat(), row, "threat"),
                stats.clearancesBlocksInterceptions(), stats.recoveries(), stats.tackles(),
                stats.defensiveContribution(), stats.totalPoints(), stats.value(), stats.selected());
    }

    private static double number(String text, String row, String field) {
        try {
            return Double.parseDouble(text);
        } catch (NullPointerException | NumberFormatException e) {
            // The text itself is left out, because this message is logged.
            throw new ReferenceDataException(row + " has no usable " + field);
        }
    }
}
