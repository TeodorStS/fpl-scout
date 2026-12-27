package ie.teodor.fplscout.ingestion;

import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Component;

import ie.teodor.fplscout.domain.Fixture;
import ie.teodor.fplscout.domain.PlayerMatchStat;
import ie.teodor.fplscout.domain.TeamMatchStat;
import ie.teodor.fplscout.fplclient.dto.FixtureDto;

/** Finds the player rows of each match of a gameweek and has them added up to club totals. */
@Component
public class TeamMatchStatCalculator {

    /** @param rows every stored player row of the gameweek */
    List<TeamMatchStat> calculate(SeasonState state, int gameweek, List<PlayerMatchStat> rows) {
        List<TeamMatchStat> result = new ArrayList<>();
        for (FixtureDto fixture : state.fixturesOf(gameweek)) {
            int homeCode = state.teamCode(fixture.homeTeamId());
            int awayCode = state.teamCode(fixture.awayTeamId());
            Fixture match = new Fixture(state.season.id(), fixture.id(), gameweek, fixture.kickoffTime(), homeCode,
                    awayCode, fixture.homeDifficulty(), fixture.awayDifficulty(), true, fixture.homeScore(),
                    fixture.awayScore());
            result.addAll(TeamMatchStat.bothSides(match,
                    rows.stream().filter(row -> row.fixtureId() == fixture.id()).toList(),
                    !state.hasSuppressedPlayer(homeCode) && !state.hasSuppressedPlayer(awayCode)));
        }
        return result;
    }
}
