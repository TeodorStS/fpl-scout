package ie.teodor.fplscout.ingestion;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import ie.teodor.fplscout.domain.Fixture;
import ie.teodor.fplscout.domain.Gameweek;
import ie.teodor.fplscout.domain.Player;
import ie.teodor.fplscout.domain.Position;
import ie.teodor.fplscout.domain.ReferenceData;
import ie.teodor.fplscout.domain.Season;
import ie.teodor.fplscout.domain.Team;
import ie.teodor.fplscout.fplclient.dto.BootstrapDto;
import ie.teodor.fplscout.fplclient.dto.ElementDto;
import ie.teodor.fplscout.fplclient.dto.EventDto;
import ie.teodor.fplscout.fplclient.dto.FixtureDto;
import ie.teodor.fplscout.fplclient.dto.TeamDto;

/**
 * Turns FPL's shapes into ours. FPL ids are reassigned every season, so everything is keyed by the
 * stable {@code code} instead. A row it does not understand fails the whole mapping.
 */
@Component
public class ReferenceMapper {

    /** FPL's element_type numbers. */
    private static final Map<Integer, Position> POSITIONS =
            Map.of(1, Position.GKP, 2, Position.DEF, 3, Position.MID, 4, Position.FWD);

    public ReferenceData map(Season season, BootstrapDto bootstrap, List<FixtureDto> fixtures) {
        if (bootstrap.teams() == null || bootstrap.elements() == null) {
            throw new ReferenceDataException("bootstrap has no teams or no players");
        }
        Map<Integer, Integer> teamCodes =
                bootstrap.teams().stream().collect(Collectors.toMap(TeamDto::id, TeamDto::code));
        return new ReferenceData(season,
                bootstrap.events().stream().map(event -> gameweek(season, event)).toList(),
                bootstrap.teams().stream().map(team -> team(season, team)).toList(),
                bootstrap.elements().stream().map(player -> player(season, player, teamCodes)).toList(),
                fixtures.stream().map(fixture -> fixture(season, fixture, teamCodes)).toList());
    }

    private static Gameweek gameweek(Season season, EventDto event) {
        if (event.deadlineTime() == null) {
            throw new ReferenceDataException("gameweek " + event.id() + " has no deadline");
        }
        return new Gameweek(season.id(), event.id(), event.deadlineTime(), event.finished(), event.dataChecked());
    }

    private static Team team(Season season, TeamDto team) {
        String row = "team " + team.id();
        return new Team(season.id(), team.code(), team.id(),
                required(team.name(), row, "name"), required(team.shortName(), row, "short_name"));
    }

    private static Player player(Season season, ElementDto player, Map<Integer, Integer> teamCodes) {
        String row = "player " + player.id();
        Position position = POSITIONS.get(player.elementType());
        if (position == null) {
            throw new ReferenceDataException(row + " has unknown element_type " + player.elementType());
        }
        return new Player(season.id(), player.code(), player.id(), required(player.webName(), row, "web_name"),
                teamCode(player.team(), row, teamCodes), position);
    }

    private static Fixture fixture(Season season, FixtureDto fixture, Map<Integer, Integer> teamCodes) {
        String row = "fixture " + fixture.id();
        return new Fixture(season.id(), fixture.id(), fixture.gameweek(), fixture.kickoffTime(),
                teamCode(fixture.homeTeamId(), row, teamCodes), teamCode(fixture.awayTeamId(), row, teamCodes),
                fixture.homeDifficulty(), fixture.awayDifficulty(), fixture.finished(),
                fixture.homeScore(), fixture.awayScore());
    }

    private static int teamCode(int teamId, String row, Map<Integer, Integer> teamCodes) {
        Integer code = teamCodes.get(teamId);
        if (code == null) {
            throw new ReferenceDataException(row + " has unknown team id " + teamId);
        }
        return code;
    }

    private static String required(String value, String row, String field) {
        if (value == null) {
            throw new ReferenceDataException(row + " has no " + field);
        }
        return value;
    }
}
