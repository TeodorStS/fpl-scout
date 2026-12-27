package ie.teodor.fplscout.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import java.io.UnsupportedEncodingException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import ie.teodor.fplscout.TestcontainersConfiguration;
import ie.teodor.fplscout.persistence.GameweekDocument;
import ie.teodor.fplscout.persistence.PlayerDocument;
import ie.teodor.fplscout.persistence.ScoutRunStore;
import ie.teodor.fplscout.persistence.SuppressedPlayerDocument;
import ie.teodor.fplscout.persistence.TeamDocument;
import ie.teodor.fplscout.scoring.Football;
import ie.teodor.fplscout.scoring.GameweekView;
import ie.teodor.fplscout.scoring.ModelParameters;
import ie.teodor.fplscout.scoring.Reason;
import ie.teodor.fplscout.scoring.ScoredPlayer;
import ie.teodor.fplscout.scoring.ScoutModel;
import ie.teodor.fplscout.scoring.ScoutRun;
import ie.teodor.fplscout.scoring.ScoutRun.Type;
import ie.teodor.fplscout.scoring.Warning;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The API as a caller sees it, with a list made from the made-up season and stored in a real MongoDB. */
@Tag("integration")
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ScoutApiIntegrationTest {

    private static final GameweekView VIEW = Football.season().view();
    private static final Instant DATA_AS_OF = VIEW.asOf().minus(Duration.ofHours(1));

    @Autowired
    MockMvc mvc;
    @Autowired
    MongoTemplate mongo;
    @Autowired
    ScoutRunStore store;
    @Autowired
    JsonMapper json;
    @MockitoBean
    Clock clock;

    private List<ScoredPlayer> picks;

    @BeforeEach
    void aFinalListIsStored() {
        Stream.of("scout_runs", "players", "teams", "gameweeks", "suppressed_players")
                .forEach(name -> mongo.remove(new Query(), name));
        when(clock.instant()).thenReturn(DATA_AS_OF.plusSeconds(600));
        picks = new ArrayList<>(new ScoutModel(ModelParameters.DEFAULT).rank(VIEW));
        for (int team = 1; team <= 4; team++) {
            mongo.insert(new TeamDocument(null, VIEW.season(), team, team, "Club " + team, "C" + team));
        }
        picks.forEach(pick -> mongo.insert(new PlayerDocument(null, VIEW.season(), pick.playerCode(),
                pick.playerCode(), "Player " + pick.playerCode(), pick.teamCode(), pick.position())));
        mongo.insert(new GameweekDocument(null, VIEW.season(), VIEW.gameweek(), VIEW.asOf(), false, false));
        // The best player is injured.
        ScoredPlayer best = picks.get(0);
        picks.set(0, new ScoredPlayer(best.playerCode(), best.teamCode(), best.position(), best.priceTenths(),
                best.ownershipPct(), best.score(), best.projectedPoints(), best.components(),
                new Reason(best.reason().summary(), best.reason().drivers(), List.of(Warning.INJURED)),
                best.upcoming()));
        store.insertFinal(run(Type.FINAL, VIEW.gameweek(), picks), List.of());
    }

    @Test
    void returnsTheBestTenWithReasonsAndWhereTheyComeFrom() {
        JsonNode answer = get("/api/v1/scout");

        assertThat(answer.get("season").asString()).isEqualTo("2026-27");
        assertThat(answer.get("asOfGameweek").asInt()).isEqualTo(20);
        assertThat(answer.get("type").asString()).isEqualTo("FINAL");
        assertThat(answer.get("late").asBoolean()).isFalse();
        assertThat(answer.get("stale").asBoolean()).isFalse();
        assertThat(answer.get("modelVersion").asString()).isEqualTo(ModelParameters.DEFAULT.version());
        assertThat(answer.get("horizonFixtures").asInt()).isEqualTo(4);
        assertThat(answer.get("source").asString()).contains("Fantasy Premier League");
        assertThat(answer.get("disclaimer").asString()).contains("Not affiliated");
        assertThat(answer.get("total").asInt()).isEqualTo(picks.size() - 1);
        assertThat(answer.get("picks")).hasSize(10);

        JsonNode first = answer.get("picks").get(0);
        ScoredPlayer expected = picks.get(1);
        assertThat(first.get("rank").asInt()).isEqualTo(1);
        assertThat(first.at("/player/code").asInt()).isEqualTo(expected.playerCode());
        assertThat(first.at("/player/name").asString()).isEqualTo("Player " + expected.playerCode());
        assertThat(first.at("/player/team/name").asString()).isEqualTo("Club " + expected.teamCode());
        assertThat(first.get("price").asDouble()).isEqualTo(expected.priceTenths() / 10.0);
        assertThat(first.at("/reason/summary").asString()).isEqualTo(expected.reason().summary());
        assertThat(first.at("/components/minutesSecurity/percentile").asInt()).isBetween(0, 100);
        assertThat(first.get("upcoming")).hasSize(4);
        assertThat(first.at("/upcoming/0/opponent/shortName").asString()).startsWith("C");
        assertThat(first.at("/upcoming/0/difficulty").asString()).isIn("EASIER", "AVERAGE", "HARDER");
    }

    @Test
    void filtersChooseButNeverChangeAScore() {
        JsonNode all = get("/api/v1/scout?limit=50&includeDoubtful=true").get("picks");
        JsonNode cheap = get("/api/v1/scout?limit=50&maxPrice=6.0&position=MID&position=FWD").get("picks");

        assertThat(cheap).isNotEmpty();
        int rank = 1;
        for (JsonNode pick : cheap) {
            assertThat(pick.get("rank").asInt()).isEqualTo(rank++);
            assertThat(pick.get("price").asDouble()).isLessThanOrEqualTo(6.0);
            assertThat(pick.at("/player/position").asString()).isIn("MID", "FWD");
            for (JsonNode other : all) {
                if (other.at("/player/code").equals(pick.at("/player/code"))) {
                    assertThat(pick.get("score")).isEqualTo(other.get("score"));
                }
            }
        }
    }

    @Test
    void thePriceLimitItselfIsIncluded() {
        ScoredPlayer player = picks.get(5);
        String price = BigDecimal.valueOf(player.priceTenths(), 1).toString();

        assertThat(codes("/api/v1/scout?limit=50&maxPrice=" + price)).contains(player.playerCode());
        assertThat(codes("/api/v1/scout?limit=50&maxPrice="
                + BigDecimal.valueOf(player.priceTenths() - 1, 1))).doesNotContain(player.playerCode());
    }

    @Test
    void theOwnershipLimitCountsOnlyForDifferentials() {
        // Everyone is owned by 9 percent.
        assertThat(codes("/api/v1/scout?differential=true")).hasSize(10);
        assertThat(codes("/api/v1/scout?differential=true&maxOwnership=8.9")).isEmpty();
        assertThat(codes("/api/v1/scout?maxOwnership=8.9")).hasSize(10);
    }

    @Test
    void anInjuredPlayerIsHiddenUntilAskedFor() {
        int injured = picks.get(0).playerCode();

        assertThat(codes("/api/v1/scout?limit=50")).doesNotContain(injured);
        JsonNode first = get("/api/v1/scout?includeDoubtful=true").get("picks").get(0);
        assertThat(first.at("/player/code").asInt()).isEqualTo(injured);
        assertThat(first.at("/reason/warnings/0").asString()).isEqualTo("INJURED");
    }

    @ParameterizedTest
    @CsvSource({"position=XYZZY,position", "maxPrice=cheap,maxPrice", "maxPrice=0,maxPrice", "maxPrice=1e99,maxPrice",
            "limit=0,limit", "limit=51,limit", "maxOwnership=101,maxOwnership", "differential=perhaps,differential",
            "includeDoubtful=perhaps,includeDoubtful"})
    void aWrongValueIsRefusedAndNamedButNotRepeated(String query, String parameter) throws Exception {
        MockHttpServletResponse response =
                mvc.perform(MockMvcRequestBuilders.get("/api/v1/scout?" + query)).andReturn().getResponse();

        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(response.getContentType()).startsWith("application/problem+json");
        JsonNode problem = json.readTree(response.getContentAsString());
        assertThat(problem.get("parameter").asString()).isEqualTo(parameter);
        assertThat(response.getContentAsString()).doesNotContain("XYZZY", "cheap", "perhaps", "1e99", "java",
                "springframework");
    }

    @Test
    void onePlayerCanBeLookedUp() {
        ScoredPlayer player = picks.get(3);

        JsonNode answer = get("/api/v1/players/" + player.playerCode());

        assertThat(answer.at("/pick/player/code").asInt()).isEqualTo(player.playerCode());
        assertThat(answer.at("/pick/rank").asInt()).isEqualTo((int) picks.stream()
                .takeWhile(other -> other != player).filter(other -> other.position() == player.position()).count() + 1);
        assertThat(answer.get("disclaimer")).isNotNull();
    }

    @Test
    void aSuppressedPlayerIsGoneAtOnceAndLooksLikeAnUnknownOne() throws Exception {
        int code = picks.get(1).playerCode();
        mongo.insert(new SuppressedPlayerDocument(code));

        assertThat(codes("/api/v1/scout?limit=50")).isNotEmpty().doesNotContain(code);
        MockHttpServletResponse suppressed = response("/api/v1/players/" + code);
        MockHttpServletResponse unknown = response("/api/v1/players/999999");
        assertThat(suppressed.getStatus()).isEqualTo(404);
        assertThat(suppressed.getContentAsString().replace(String.valueOf(code), ""))
                .isEqualTo(unknown.getContentAsString().replace("999999", ""));
    }

    @Test
    void metaTellsTheNextDeadlineAndWhetherTheDataIsOld() {
        JsonNode fresh = get("/api/v1/meta");
        assertThat(fresh.get("nextGameweek").asInt()).isEqualTo(20);
        assertThat(Instant.parse(fresh.get("nextDeadline").asString())).isEqualTo(VIEW.asOf());
        assertThat(fresh.get("stale").asBoolean()).isFalse();

        when(clock.instant()).thenReturn(DATA_AS_OF.plus(Duration.ofHours(31)));
        JsonNode old = get("/api/v1/meta");
        assertThat(old.get("stale").asBoolean()).isTrue();
        assertThat(old.get("nextDeadline").isNull()).isTrue();
    }

    @Test
    void theNewestGameweekWinsAndAFinalListBeatsAnEarlyOne() {
        store.replaceEarly(run(Type.EARLY, 20, picks.subList(0, 5)));
        assertThat(get("/api/v1/meta").get("type").asString()).isEqualTo("FINAL");

        store.replaceEarly(run(Type.EARLY, 21, picks.subList(0, 5)));
        JsonNode meta = get("/api/v1/meta");
        assertThat(meta.get("type").asString()).isEqualTo("EARLY");
        assertThat(meta.get("asOfGameweek").asInt()).isEqualTo(21);
    }

    @Test
    void withoutAListTheAnswerSaysSo() throws Exception {
        mongo.remove(new Query(), "scout_runs");

        MockHttpServletResponse response = response("/api/v1/scout");

        assertThat(response.getStatus()).isEqualTo(503);
        assertThat(json.readTree(response.getContentAsString()).get("detail").asString())
                .isEqualTo("There is no list yet");
    }

    @Test
    void noAnswerContainsNewsOrAPhoto() throws Exception {
        for (String path : List.of("/api/v1/scout?limit=50&includeDoubtful=true", "/api/v1/meta",
                "/api/v1/players/" + picks.get(0).playerCode(), "/api/v1/players/1", "/api/v1/scout?limit=0")) {
            assertThat(response(path).getContentAsString()).as(path).isNotEmpty()
                    .doesNotContainIgnoringCase("news").doesNotContainIgnoringCase("photo");
        }
    }

    private static ScoutRun run(Type type, int gameweek, List<ScoredPlayer> picks) {
        return new ScoutRun(VIEW.season(), gameweek, type, ModelParameters.DEFAULT.version(), 4, VIEW.asOf(), DATA_AS_OF, DATA_AS_OF,
                List.copyOf(picks));
    }

    private List<Integer> codes(String path) {
        List<Integer> codes = new ArrayList<>();
        get(path).get("picks").forEach(pick -> codes.add(pick.at("/player/code").asInt()));
        return codes;
    }

    private JsonNode get(String path) {
        MockHttpServletResponse response = response(path);
        assertThat(response.getStatus()).as(path).isEqualTo(200);
        try {
            return json.readTree(response.getContentAsString());
        } catch (UnsupportedEncodingException e) {
            throw new AssertionError(e);
        }
    }

    private MockHttpServletResponse response(String path) {
        try {
            return mvc.perform(MockMvcRequestBuilders.get(path)).andReturn().getResponse();
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }
}
