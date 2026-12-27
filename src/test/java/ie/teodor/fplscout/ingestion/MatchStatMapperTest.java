package ie.teodor.fplscout.ingestion;

import static ie.teodor.fplscout.TestData.savedResponse;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import ie.teodor.fplscout.domain.PlayerMatchStat;
import ie.teodor.fplscout.domain.Season;
import ie.teodor.fplscout.fplclient.dto.BootstrapDto;
import ie.teodor.fplscout.fplclient.dto.ElementSummaryDto;
import ie.teodor.fplscout.fplclient.dto.FixtureDto;
import ie.teodor.fplscout.fplclient.dto.GameweekLiveDto;
import ie.teodor.fplscout.fplclient.dto.MatchStatsDto;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** Saved real responses for gameweek 10, in which Raya kept a clean sheet at home. */
class MatchStatMapperTest {

    private static final int RAYA = 154561;

    private final JsonMapper json = JsonMapper.builder().build();
    private final MatchStatMapper mapper = new MatchStatMapper();
    private final SeasonState state = new SeasonState(new RawCopies.Newest(Instant.parse("2026-11-12T09:00:00Z"),
            new Season("2026-27", Instant.parse("2026-08-21T17:30:00Z"), Season.Status.ACTIVE),
            json.readValue(savedResponse("bootstrap-static.json"), BootstrapDto.class),
            json.readValue(savedResponse("fixtures.json"), new TypeReference<List<FixtureDto>>() { })), Set.of(), Set.of());

    @Test
    void mapsAnElementSummaryRow() {
        PlayerMatchStat row = fromSummary();

        assertThat(row.playerCode()).isEqualTo(RAYA);
        assertThat(row.fixtureId()).isEqualTo(91);
        assertThat(row.gameweek()).isEqualTo(10);
        assertThat(row.kickoff()).isEqualTo("2026-11-07T15:00:00Z");
        assertThat(row.teamCode()).isEqualTo(3);
        assertThat(row.wasHome()).isTrue();
        assertThat(row.minutes()).isEqualTo(90);
        assertThat(row.started()).isTrue();
        assertThat(row.cleanSheet()).isTrue();
        assertThat(row.xGC()).isEqualTo(0.36);
        assertThat(row.saves()).isEqualTo(2);
        assertThat(row.totalPoints()).isEqualTo(6);
        assertThat(row.priceTenths()).isEqualTo(62);
        assertThat(row.selectedBy()).isEqualTo(5315509);
    }

    @Test
    void theGameweekCallGivesTheSameRowWithoutPriceAndOwnership() {
        GameweekLiveDto live = json.readValue(savedResponse("event-live-10.json"), GameweekLiveDto.class);
        MatchStatsDto stats = live.elements().stream().filter(player -> player.id() == 1).findFirst().orElseThrow()
                .stats();

        PlayerMatchStat row = mapper.map(state, RAYA, state.fixtures.get(91), true, stats);

        assertThat(row).usingRecursiveComparison().ignoringFields("priceTenths", "selectedBy")
                .isEqualTo(fromSummary());
        assertThat(row.priceTenths()).isNull();
        assertThat(row.selectedBy()).isNull();
    }

    @Test
    void anUnreadableNumberNamesTheRowButNotTheText() {
        ObjectNode broken = (ObjectNode) json.readTree(savedResponse("event-live-10.json"))
                .get("elements").get(0).get("stats");
        broken.put("expected_goals", "Knee");
        MatchStatsDto stats = json.treeToValue(broken, MatchStatsDto.class);

        assertThatThrownBy(() -> mapper.map(state, RAYA, state.fixtures.get(91), true, stats))
                .isInstanceOf(ReferenceDataException.class)
                .hasMessage("player code 154561 in fixture 91 has no usable expected_goals");
    }

    private PlayerMatchStat fromSummary() {
        MatchStatsDto match = json.readValue(savedResponse("element-summary-1.json"), ElementSummaryDto.class)
                .history().get(9);
        return mapper.map(state, RAYA, state.fixtures.get(match.fixture()), match.wasHome(), match);
    }
}
