package ie.teodor.fplscout.ingestion;

import static ie.teodor.fplscout.TestData.savedResponse;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;

import ie.teodor.fplscout.domain.Fixture;
import ie.teodor.fplscout.domain.Gameweek;
import ie.teodor.fplscout.domain.Player;
import ie.teodor.fplscout.domain.Position;
import ie.teodor.fplscout.domain.ReferenceData;
import ie.teodor.fplscout.domain.Season;
import ie.teodor.fplscout.domain.Team;
import ie.teodor.fplscout.fplclient.dto.BootstrapDto;
import ie.teodor.fplscout.fplclient.dto.ElementDto;
import ie.teodor.fplscout.fplclient.dto.FixtureDto;
import ie.teodor.fplscout.fplclient.dto.TeamDto;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

class ReferenceMapperTest {

    private static final Season SEASON =
            new Season("2026-27", Instant.parse("2026-08-21T17:30:00Z"), Season.Status.ACTIVE);
    private static final TeamDto ARSENAL = new TeamDto(1, 3, "Arsenal", "ARS");

    private final ReferenceMapper mapper = new ReferenceMapper();

    @Test
    void mapsTheSavedResponsesOntoStableCodes() {
        JsonMapper json = JsonMapper.builder().build();
        ReferenceData data = mapper.map(SEASON,
                json.readValue(savedResponse("bootstrap-static.json"), BootstrapDto.class),
                json.readValue(savedResponse("fixtures.json"), new TypeReference<>() { }));

        assertThat(data.gameweeks()).hasSize(38).contains(new Gameweek("2026-27", 10,
                Instant.parse("2026-11-06T18:30:00Z"), true, true));
        assertThat(data.teams()).hasSize(20).contains(new Team("2026-27", 43, 15, "Man City", "MCI"));
        assertThat(data.players()).hasSize(5)
                .contains(new Player("2026-27", 466052, 399, "Cherki", 43, Position.MID))
                .extracting(Player::position)
                .containsExactly(Position.GKP, Position.DEF, Position.MID, Position.MID, Position.FWD);
        assertThat(data.fixtures()).hasSize(380);
        assertThat(data.fixtures().get(379)).isEqualTo(new Fixture("2026-27", 380, 38,
                Instant.parse("2027-05-30T15:00:00Z"), 56, 43, 4, 3, false, null, null));
    }

    @Test
    void refusesAnUnknownPosition() {
        assertThatThrownBy(() -> mapper.map(SEASON, bootstrap(player(7, 1, 5)), List.of()))
                .isInstanceOf(ReferenceDataException.class)
                .hasMessage("player 7 has unknown element_type 5");
    }

    @Test
    void refusesAPlayerWithAnUnknownTeam() {
        assertThatThrownBy(() -> mapper.map(SEASON, bootstrap(player(7, 99, 1)), List.of()))
                .isInstanceOf(ReferenceDataException.class)
                .hasMessage("player 7 has unknown team id 99");
    }

    @Test
    void refusesAFixtureWithAnUnknownTeam() {
        FixtureDto fixture = new FixtureDto(5, 50, 1, null, false, false, 1, 99, null, null, 3, 3);

        assertThatThrownBy(() -> mapper.map(SEASON, bootstrap(), List.of(fixture)))
                .isInstanceOf(ReferenceDataException.class)
                .hasMessage("fixture 5 has unknown team id 99");
    }

    private static BootstrapDto bootstrap(ElementDto... players) {
        return new BootstrapDto(List.of(), List.of(ARSENAL), List.of(players), null);
    }

    private static ElementDto player(int id, int team, int elementType) {
        return new ElementDto(id, 1000 + id, "Someone", team, elementType, 50, 0, "a", null, null, "0.0", 0, 0, 0, null, null,
                null, null, "0.00");
    }
}
