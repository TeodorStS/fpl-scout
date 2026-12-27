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
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import ie.teodor.fplscout.TestcontainersConfiguration;
import ie.teodor.fplscout.domain.PlayerMatchStat;
import ie.teodor.fplscout.domain.TeamMatchStat;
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
import ie.teodor.fplscout.scoring.ScoredPlayer.Upcoming;
import ie.teodor.fplscout.scoring.ScoutModel;
import ie.teodor.fplscout.scoring.ScoutRun;
import ie.teodor.fplscout.scoring.ScoutRun.Type;
import ie.teodor.fplscout.scoring.Warning;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The API as a caller sees it, with a list made from the made-up season and stored in a real MongoDB. */
@Tag("integration")
@SpringBootTest(properties = "fplscout.public-contact-email=hello@example.com")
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

    private static int listsMade;

    private List<ScoredPlayer> picks;

    @BeforeEach
    void aFinalListIsStored() {
        Stream.of("scout_runs", "player_match_stats", "team_match_stats", "players", "teams", "gameweeks", "suppressed_players")
                .forEach(name -> mongo.remove(new Query(), name));
        when(clock.instant()).thenReturn(DATA_AS_OF.plusSeconds(600));
        picks = new ArrayList<>(new ScoutModel(ModelParameters.DEFAULT).rank(VIEW).stream()
                .map(ScoutApiIntegrationTest::withFourOpponents).toList());
        for (int team = 1; team <= 8; team++) {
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
    void aPastListShowsTheRealPointsOnceAllMatchesArePlayed() {
        String path = "/api/v1/scout/runs/20";
        JsonNode before = get(path);
        assertThat(before.get("complete").asBoolean()).isFalse();
        assertThat(before.get("averagePoints").isNull()).isTrue();
        assertThat(before.at("/picks/0/points").isNull()).isTrue();
        // Four clubs have fewer than five goalkeepers.
        assertThat(before.get("picks")).hasSizeBetween(16, 20);

        // One match before the deadline and one that the list didn't look at: neither may count.
        for (ScoredPlayer pick : picks) {
            mongo.insert(played(pick, new Upcoming(19, 98, true, null), 0, 50), "player_match_stats");
            mongo.insert(played(pick, new Upcoming(24, 99, true, null), 5, 50), "player_match_stats");
            for (int match = 0; match < 4; match++) {
                mongo.insert(played(pick, pick.upcoming().get(match), match + 1, 3), "player_match_stats");
            }
        }
        everyClubPlays(3);
        JsonNode running = get(path);
        assertThat(running.get("complete").asBoolean()).as("kept for a while").isFalse();
        assertThat(running.at("/picks/0/points").isNull()).isTrue();

        when(clock.instant()).thenReturn(DATA_AS_OF.plusSeconds(1200));
        running = get(path);
        assertThat(running.get("complete").asBoolean()).isFalse();
        assertThat(running.get("averagePoints").isNull()).isTrue();
        assertThat(running.at("/picks/0/matchesPlayed").asInt()).isEqualTo(3);
        assertThat(get("/api/v1/scout/runs").at("/runs/0/averagePoints").isNull()).isTrue();

        everyClubPlays(4);
        when(clock.instant()).thenReturn(DATA_AS_OF.plusSeconds(1800));
        JsonNode after = get(path);
        assertThat(after.get("complete").asBoolean()).isTrue();
        assertThat(after.get("averagePoints").asDouble()).isEqualTo(12);
        assertThat(after.at("/picks/0/rank").asInt()).isEqualTo(1);
        assertThat(after.get("picks")).allSatisfy(pick -> {
            assertThat(pick.get("points").asInt()).isEqualTo(12);
            assertThat(pick.get("matchesPlayed").asInt()).isEqualTo(4);
        });
        JsonNode listed = get("/api/v1/scout/runs").at("/runs/0");
        assertThat(listed.get("complete").asBoolean()).isTrue();
        assertThat(listed.get("averagePoints").asDouble()).isEqualTo(12);
        assertThat(listed.get("averageProjectedPoints")).isEqualTo(after.get("averageProjectedPoints"));
    }

    @Test
    void aPickWhoLeavesTheLeagueCountsAsZeroAndDoesNotHoldUpTheResult() {
        everyClubPlays(4);

        JsonNode answer = get("/api/v1/scout/runs/20");

        assertThat(answer.get("complete").asBoolean()).isTrue();
        assertThat(answer.get("averagePoints").asDouble()).isZero();
        assertThat(answer.at("/picks/0/points").asInt()).isZero();
        assertThat(answer.at("/picks/0/matchesPlayed").asInt()).isEqualTo(4);
    }

    @Test
    void aPastListLeavesOutWhomThePicksPageHid() {
        assertThat(codes("/api/v1/scout/runs/20")).isNotEmpty().doesNotContain(picks.get(0).playerCode());
    }

    @Test
    void theNewestListIsReadOnlyOnce() {
        int code = picks.get(1).playerCode();
        get("/api/v1/scout");
        mongo.updateFirst(new Query(Criteria.where("code").is(code)), Update.update("webName", "Renamed"), "players");
        assertThat(get("/api/v1/scout").at("/picks/0/player/name").asString()).isEqualTo("Player " + code);

        mongo.remove(new Query(), "scout_runs");
        store.insertFinal(run(Type.FINAL, VIEW.gameweek(), picks), List.of());
        assertThat(get("/api/v1/scout").at("/picks/0/player/name").asString()).isEqualTo("Renamed");
    }

    @Test
    void metaGivesTheContactAddressFromTheSettings() {
        assertThat(get("/api/v1/meta").get("contactEmail").asString()).isEqualTo("hello@example.com");
    }

    @Test
    void everyPageOfTheWebsiteIsServedWithTheSecurityHeaders() {
        for (String page : List.of("/", "/players/123", "/track-record", "/about")) {
            MockHttpServletResponse response = response(page);
            assertThat(response.getStatus()).as(page).isEqualTo(200);
            assertThat(response.getForwardedUrl()).as(page).isEqualTo("/index.html");
        }
        for (String path : List.of("/about", "/api/v1/meta", "/api/v1/nothing")) {
            MockHttpServletResponse response = response(path);
            assertThat(response.getHeader("Content-Security-Policy")).as(path)
                    .contains("default-src 'none'", "script-src 'self'", "frame-ancestors 'none'")
                    .doesNotContain("unsafe", "http", "*");
            assertThat(response.getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
            assertThat(response.getHeader("Cache-Control")).isEqualTo("no-cache");
        }
        assertThat(response("/api/v1/nothing").getStatus()).isEqualTo(404);
    }

    @Test
    void onlyFinalListsMadeInTimeAreInTheTrackRecord() throws Exception {
        store.insertFinal(new ScoutRun(VIEW.season(), 21, Type.FINAL, "v2.1", 4, VIEW.asOf(), VIEW.asOf(), DATA_AS_OF,
                List.copyOf(picks)), List.of());
        store.replaceEarly(run(Type.EARLY, 22, picks));

        JsonNode answer = get("/api/v1/scout/runs");

        assertThat(answer.get("runs")).hasSize(1);
        assertThat(answer.at("/runs/0/gameweek").asInt()).isEqualTo(20);
        assertThat(answer.get("disclaimer").asString()).contains("Not affiliated");
        for (int gameweek : new int[]{21, 22, 23}) {
            assertThat(response("/api/v1/scout/runs/" + gameweek).getStatus()).isEqualTo(404);
        }
        assertThat(response("/api/v1/scout/runs/XYZZY").getStatus()).isEqualTo(400);
        assertThat(response("/api/v1/scout/runs/XYZZY").getContentAsString().replace("/runs/XYZZY", ""))
                .doesNotContain("XYZZY");
    }

    @Test
    void aSuppressedPlayerIsNotInAPastList() {
        int code = get("/api/v1/scout/runs/20").at("/picks/0/player/code").asInt();
        mongo.insert(new SuppressedPlayerDocument(code));

        assertThat(codes("/api/v1/scout/runs/20")).isNotEmpty().doesNotContain(code);
    }

    @Test
    void theBacktestIsServedAsItWasStored() {
        JsonNode result = get("/api/v1/backtest/summary").at("/results/0");

        assertThat(result.get("testSeason").asString()).isEqualTo("2025-26");
        assertThat(result.get("tunedOn")).hasSize(3);
        assertThat(result.get("methods")).hasSize(25);
        assertThat(result.at("/methods/0/modelAdvantage").isNull()).isTrue();
        assertThat(result.at("/methods/1/modelAdvantage/low").isNumber()).isTrue();
    }

    @Test
    void noAnswerContainsNewsOrAPhoto() throws Exception {
        for (String path : List.of("/api/v1/scout?limit=50&includeDoubtful=true", "/api/v1/meta",
                "/api/v1/players/" + picks.get(0).playerCode(), "/api/v1/players/1", "/api/v1/scout?limit=0",
                "/api/v1/scout/runs", "/api/v1/scout/runs/20", "/api/v1/backtest/summary")) {
            assertThat(response(path).getContentAsString()).as(path).isNotEmpty()
                    .doesNotContainIgnoringCase("news").doesNotContainIgnoringCase("photo");
        }
    }

    /** The made-up league is so small that clubs meet twice at the same ground, which a real one never does. */
    private static ScoredPlayer withFourOpponents(ScoredPlayer pick) {
        List<Upcoming> matches = new ArrayList<>();
        for (Upcoming match : pick.upcoming()) {
            matches.add(new Upcoming(match.gameweek(), 5 + matches.size(), match.home(), match.difficulty()));
        }
        return new ScoredPlayer(pick.playerCode(), pick.teamCode(), pick.position(), pick.priceTenths(),
                pick.ownershipPct(), pick.score(), pick.projectedPoints(), pick.components(), pick.reason(), matches);
    }

    private static ScoutRun run(Type type, int gameweek, List<ScoredPlayer> picks) {
        return new ScoutRun(VIEW.season(), gameweek, type, ModelParameters.DEFAULT.version(), 4, VIEW.asOf(),
                // Never the same moment twice, because the app keeps a list until there is a newer one.
                DATA_AS_OF.plusMillis(++listsMade), DATA_AS_OF, List.copyOf(picks));
    }

    /** Each club has played this many of the four matches that the list looked at. */
    private void everyClubPlays(int matches) {
        mongo.remove(new Query(), "team_match_stats");
        for (int team = 1; team <= 4; team++) {
            int code = team;
            List<Upcoming> upcoming = picks.stream().filter(pick -> pick.teamCode() == code).findFirst().orElseThrow()
                    .upcoming();
            for (int match = 0; match < matches; match++) {
                Upcoming played = upcoming.get(match);
                mongo.insert(new TeamMatchStat(VIEW.season(), code, 100 + match, played.gameweek(),
                        VIEW.asOf().plus(Duration.ofDays(7L * match + 1)), played.opponentCode(), played.home(), 1, 1,
                        1, 1, true), "team_match_stats");
            }
        }
    }

    /** Number 0 is before the deadline. */
    private static PlayerMatchStat played(ScoredPlayer player, Upcoming match, int number, int points) {
        return new PlayerMatchStat(VIEW.season(), player.playerCode(), number, match.gameweek(),
                VIEW.asOf().plus(Duration.ofDays(7L * number - 1)), player.teamCode(), match.opponentCode(),
                match.home(), 90, true, 0, 0, 0, 0, 0,
                false, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, points, null, null);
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
