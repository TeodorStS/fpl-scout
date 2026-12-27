package ie.teodor.fplscout.ingestion;

import static ie.teodor.fplscout.TestData.savedResponse;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;

import ie.teodor.fplscout.TestcontainersConfiguration;
import ie.teodor.fplscout.domain.PlayerMatchStat;
import ie.teodor.fplscout.domain.TeamMatchStat;
import ie.teodor.fplscout.fplclient.FplClientException;
import ie.teodor.fplscout.fplclient.FplEndpoint;
import ie.teodor.fplscout.fplclient.dto.ElementSummaryDto;
import ie.teodor.fplscout.persistence.MatchStatStore;
import ie.teodor.fplscout.persistence.RawResponseDocument;
import ie.teodor.fplscout.persistence.RawResponseRepository;
import ie.teodor.fplscout.persistence.SuppressedPlayerDocument;
import ie.teodor.fplscout.persistence.SuppressedPlayerDocument.Known;
import ie.teodor.fplscout.persistence.SuppressedPlayers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The match stats against a real MongoDB in Docker, with a fake FPL client. The saved bootstrap has
 * five players and ten final gameweeks. Every match gives a player one point unless a test says so.
 */
@Tag("integration")
@ExtendWith(OutputCaptureExtension.class)
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class MatchStatSyncIntegrationTest {

    private static final int RAYA = 154561;
    private static final int CHERKI = 466052;
    private static final int ARSENAL = 1;
    private static final int MAN_CITY = 15;
    /** FPL id to team id. */
    private static final Map<Integer, Integer> PLAYERS = new TreeMap<>(
            Map.of(1, ARSENAL, 4, ARSENAL, 12, ARSENAL, 399, MAN_CITY, 411, MAN_CITY));

    @Autowired
    MongoTemplate mongo;
    @Autowired
    RawResponseRepository rawResponses;
    @Autowired
    RawCopies rawCopies;
    @Autowired
    SuppressedPlayers suppressedPlayers;
    @Autowired
    MatchStatStore store;
    @Autowired
    RawBodySanitiser sanitiser;
    @Autowired
    SuppressedPlayerFilter filter;
    @Autowired
    JsonMapper json;

    private final FakeFplClient client = new FakeFplClient();
    private ObjectNode bootstrap;
    private ArrayNode fixtures;

    @BeforeEach
    void startEmpty() {
        // Empties the collections but keeps their indexes.
        Stream.of("raw_responses", "suppressed_players", "player_match_stats", "team_match_stats",
                "match_stats_progress").forEach(collection -> mongo.remove(new Query(), collection));
        bootstrap = (ObjectNode) json.readTree(savedResponse("bootstrap-static.json"));
        fixtures = (ArrayNode) json.readTree(savedResponse("fixtures.json"));
        bootstrap.get("elements").forEach(player -> ((ObjectNode) player).put("total_points", 10));
        serveSummaries();
        storeCopies("2026-11-12");
    }

    @Test
    void theBackfillStoresOneRowPerPlayerPerMatchAndRunningAgainChangesNothing() {
        run("2026-11-12");

        List<Document> first = everything();
        assertThat(playerRows()).hasSize(5 * 10).allMatch(row -> row.priceTenths() == 62);
        assertThat(teamRows()).hasSize(2 * 100);
        assertThat(client.summaryCalls).containsExactlyInAnyOrderElementsOf(PLAYERS.keySet());

        client.summaryCalls.clear();
        run("2026-11-12");

        assertThat(everything()).isEqualTo(first);
        assertThat(client.summaryCalls).isEmpty();
        assertThat(client.liveCalls).isEmpty();
    }

    @Test
    void theUniqueIndexesExist() {
        assertThat(uniqueIndexesOf("player_match_stats")).containsExactly("season_player_fixture_unique");
        assertThat(uniqueIndexesOf("team_match_stats")).containsExactly("season_team_fixture_unique");
    }

    @Test
    void anInterruptedBackfillContinuesWithThePlayersStillMissing() {
        ElementSummaryDto cherki = client.summaries.remove(399);
        run("2026-11-12");
        assertThat(playerRows()).hasSize(4 * 10);

        client.summaries.put(399, cherki);
        client.summaryCalls.clear();
        run("2026-11-12");

        assertThat(client.summaryCalls).containsExactly(399);
        assertThat(playerRows()).hasSize(5 * 10);
    }

    @Test
    void theBackfillStopsWhenFplIsDown() {
        client.summaries.clear();

        assertThatThrownBy(() -> run("2026-11-12")).isInstanceOf(FplClientException.class)
                .hasMessage("stopped after 5 failures in a row");
    }

    @Test
    void aNewGameweekIsLoadedWithOneCallAndOnlyOnce() {
        run("2026-11-12");
        client.summaryCalls.clear();

        finishGameweek11(true);
        serveLive(11);
        run("2026-11-25");
        run("2026-11-25");

        assertThat(client.liveCalls).containsExactly(11);
        assertThat(client.summaryCalls).isEmpty();
        assertThat(playerRows()).hasSize(5 * 11);
        assertThat(rowsOf(CHERKI, 11)).singleElement().satisfies(row -> {
            assertThat(row.teamCode()).isEqualTo(43);
            assertThat(row.priceTenths()).isNull();
        });
        assertThat(rawResponses.findByEndpointAndFetchedOn("event-live-11", "2026-11-25")).isPresent();
    }

    @Test
    void aGameweekFplHasNotCheckedYetIsLeftAlone() {
        run("2026-11-12");

        finishGameweek11(false);
        serveLive(11);
        run("2026-11-25");

        assertThat(client.liveCalls).isEmpty();
        assertThat(playerRows()).hasSize(5 * 10);
    }

    @Test
    void aDoubleGameweekGivesTwoSeparateRows() {
        run("2026-11-12");
        client.summaryCalls.clear();

        // Arsenal's gameweek 13 match moves into gameweek 11.
        ObjectNode moved = matchOf(ARSENAL, 13);
        moved.put("event", 11);
        finishGameweek11(true);
        serveLive(11);
        serveSummaries();
        // The matches are told apart by their points: 1 in the first and 7 in the moved one.
        client.summaries.put(1, summary(ARSENAL, 11, Map.of(moved.get("id").asInt(), 7)));
        run("2026-11-25");

        assertThat(rowsOf(RAYA, 11)).extracting(PlayerMatchStat::fixtureId, PlayerMatchStat::totalPoints)
                .containsExactlyInAnyOrder(tuple(matchId(ARSENAL, 11, moved), 1), tuple(moved.get("id").asInt(), 7));
        assertThat(rowsOf(CHERKI, 11)).hasSize(1);
        assertThat(client.summaryCalls.subList(0, 3)).containsExactly(1, 4, 12);
    }

    @Test
    void aFailureInsideAGameweekStoresNothingOfItAndTheRetryReusesTheStoredCall() {
        run("2026-11-12");
        matchOf(ARSENAL, 13).put("event", 11);
        finishGameweek11(true);
        serveLive(11);
        serveSummaries();
        ElementSummaryDto saka = client.summaries.remove(12);

        assertThatThrownBy(() -> run("2026-11-25")).isInstanceOf(FplClientException.class);
        assertThat(playerRows()).hasSize(5 * 10);

        client.summaries.put(12, saka);
        run("2026-11-25");
        assertThat(playerRows()).hasSize(5 * 10 + 3 * 2 + 2);
        assertThat(client.liveCalls).containsExactly(11);
    }

    @Test
    void aPlayerWhoMovedKeepsHisOldClubInOldMatches() {
        // Cherki is an Arsenal player today, but played gameweek 11 for Man City.
        run("2026-11-12");
        finishGameweek11(true);
        serveLive(11);
        player(CHERKI).put("team", ARSENAL);
        run("2026-11-25");

        assertThat(rowsOf(CHERKI, 11)).singleElement().satisfies(row -> assertThat(row.teamCode()).isEqualTo(43));
        assertThat(playerRows()).filteredOn(row -> row.playerCode() == CHERKI).hasSize(11)
                .allMatch(row -> row.teamCode() == 43);
    }

    @Test
    void aWrongTotalIsFetchedAgainOnceADay(CapturedOutput output) {
        run("2026-11-12");
        client.summaryCalls.clear();

        // FPL gives Raya two extra points for gameweek 3 afterwards.
        int corrected = matchOf(ARSENAL, 3).get("id").asInt();
        player(RAYA).put("total_points", 12);
        client.summaries.put(1, summary(ARSENAL, 10, Map.of(corrected, 3)));
        run("2026-11-13");
        run("2026-11-13");

        assertThat(client.summaryCalls).containsExactly(1);
        assertThat(rowsOf(RAYA, 3)).singleElement().satisfies(row -> assertThat(row.totalPoints()).isEqualTo(3));
        assertThat(output).contains("Match points of all 5 players add up");
    }

    @Test
    void aTotalThatStaysWrongIsReportedByPlayerCode(CapturedOutput output) {
        player(RAYA).put("total_points", 99);

        run("2026-11-13");

        assertThat(output).contains("still differ from FPL's totals for player codes [154561]");
    }

    @Test
    void totalsAreNotComparedBeforeTheFirstFinalGameweek() {
        for (JsonNode event : bootstrap.get("events")) {
            ((ObjectNode) event).put("finished", false).put("data_checked", false).put("is_current", false);
        }

        run("2026-11-13");

        assertThat(client.summaryCalls).isEmpty();
    }

    @Test
    void totalsAreNotComparedWhileAGameweekIsInProgress() {
        ((ObjectNode) bootstrap.get("events").get(9)).put("is_current", false);
        ((ObjectNode) bootstrap.get("events").get(10)).put("is_current", true);
        player(RAYA).put("total_points", 12);

        run("2026-11-21");

        assertThat(client.summaryCalls).hasSize(5);
    }

    @Test
    void aSuppressedPlayerIsNeverFetchedOrStoredAndHisClubsMatchesAreIncomplete() {
        mongo.insert(new SuppressedPlayerDocument(CHERKI, Map.of("2026-27", new Known(399, 43)), true));

        run("2026-11-12");

        assertThat(client.summaryCalls).doesNotContain(399);
        assertThat(playerRows()).hasSize(4 * 10).noneMatch(row -> row.playerCode() == CHERKI);
        assertThat(teamRows()).filteredOn(row -> row.teamCode() == 43).hasSize(10).noneMatch(TeamMatchStat::complete);
    }

    @Test
    void suppressingAStoredPlayerRemovesHisRows() {
        run("2026-11-12");
        mongo.insert(new SuppressedPlayerDocument(CHERKI));

        run("2026-11-12");

        assertThat(playerRows()).hasSize(4 * 10).noneMatch(row -> row.playerCode() == CHERKI);
    }

    /** Stores the day's copies as the archive would, then runs the sync at 10:00 that day. */
    private void run(String day) {
        storeCopies(day);
        Clock clock = Clock.fixed(Instant.parse(day + "T10:00:00Z"), ZoneOffset.UTC);
        GameweekLoader loader = new GameweekLoader(client, sanitiser, filter, rawResponses,
                new MatchStatMapper(), json, clock);
        new MatchStatSync(rawCopies, suppressedPlayers, loader, new TeamMatchStatCalculator(), store).run();
    }

    private void storeCopies(String day) {
        store(FplEndpoint.BOOTSTRAP, day, bootstrap);
        store(FplEndpoint.FIXTURES, day, fixtures);
    }

    private void store(FplEndpoint endpoint, String day, JsonNode body) {
        rawResponses.findByEndpointAndFetchedOn(endpoint.id(), day).ifPresent(rawResponses::delete);
        rawResponses.insert(RawResponseDocument.of(endpoint.id(), "2026-27", 10, Instant.parse(day + "T09:00:00Z"),
                json.writeValueAsBytes(body)));
    }

    private void finishGameweek11(boolean checked) {
        ((ObjectNode) bootstrap.get("events").get(9)).put("is_current", false);
        ((ObjectNode) bootstrap.get("events").get(10)).put("is_current", true).put("finished", true)
                .put("data_checked", checked);
        for (JsonNode fixture : fixtures) {
            if (fixture.get("event").asInt() == 11) {
                ((ObjectNode) fixture).put("finished", true).put("team_h_score", 0).put("team_a_score", 0);
            }
        }
        for (JsonNode player : bootstrap.get("elements")) {
            int matches = matchesOf(player.get("team").asInt(), 11).size();
            ((ObjectNode) player).put("total_points", matches);
        }
        serveSummaries();
    }

    private void serveSummaries() {
        PLAYERS.forEach((id, team) -> client.summaries.put(id, summary(team, 38, Map.of())));
    }

    /** Raya's saved row, repeated for each of the club's matches up to this gameweek. */
    private ElementSummaryDto summary(int team, int lastGameweek, Map<Integer, Integer> pointsByFixture) {
        ObjectNode template = (ObjectNode) json.readTree(savedResponse("element-summary-1.json"))
                .get("history").get(9);
        ArrayNode history = json.createArrayNode();
        for (JsonNode fixture : matchesOf(team, lastGameweek)) {
            int id = fixture.get("id").asInt();
            history.add(template.deepCopy().put("fixture", id).put("round", fixture.get("event").asInt())
                    .put("was_home", fixture.get("team_h").asInt() == team)
                    .put("total_points", pointsByFixture.getOrDefault(id, 1)));
        }
        ObjectNode body = json.createObjectNode();
        body.set("history", history);
        return json.treeToValue(body, ElementSummaryDto.class);
    }

    /** As FPL does, with one entry per match and the stats added up over them. */
    private void serveLive(int gameweek) {
        ObjectNode saved = (ObjectNode) json.readTree(savedResponse("event-live-10.json"));
        for (JsonNode player : saved.get("elements")) {
            int team = PLAYERS.get(player.get("id").asInt());
            ArrayNode explain = json.createArrayNode();
            matchesOf(team, gameweek).stream().filter(match -> match.get("event").asInt() == gameweek)
                    .forEach(match -> explain.addObject().put("fixture", match.get("id").asInt()));
            ((ObjectNode) player).set("explain", explain);
            ((ObjectNode) player.get("stats")).put("total_points", explain.size());
        }
        client.live.put(gameweek, json.writeValueAsBytes(saved));
    }

    private List<ObjectNode> matchesOf(int team, int lastGameweek) {
        List<ObjectNode> matches = new ArrayList<>();
        for (JsonNode fixture : fixtures) {
            if (fixture.get("event").asInt() <= lastGameweek
                    && (fixture.get("team_h").asInt() == team || fixture.get("team_a").asInt() == team)) {
                matches.add((ObjectNode) fixture);
            }
        }
        return matches;
    }

    private ObjectNode matchOf(int team, int gameweek) {
        return matchesOf(team, gameweek).stream().filter(match -> match.get("event").asInt() == gameweek)
                .findFirst().orElseThrow();
    }

    private int matchId(int team, int gameweek, ObjectNode except) {
        return matchesOf(team, gameweek).stream()
                .filter(match -> match.get("event").asInt() == gameweek && match != except)
                .findFirst().orElseThrow().get("id").asInt();
    }

    private ObjectNode player(int code) {
        for (JsonNode element : bootstrap.get("elements")) {
            if (element.get("code").asInt() == code) {
                return (ObjectNode) element;
            }
        }
        throw new AssertionError("no player " + code);
    }

    private List<PlayerMatchStat> rowsOf(int code, int gameweek) {
        return playerRows().stream().filter(row -> row.playerCode() == code && row.gameweek() == gameweek).toList();
    }

    private List<PlayerMatchStat> playerRows() {
        return mongo.findAll(PlayerMatchStat.class, "player_match_stats");
    }

    private List<TeamMatchStat> teamRows() {
        return mongo.findAll(TeamMatchStat.class, "team_match_stats");
    }

    /** All match documents, MongoDB ids included. */
    private List<Document> everything() {
        return Arrays.asList("player_match_stats", "team_match_stats", "match_stats_progress").stream()
                .flatMap(collection -> mongo.findAll(Document.class, collection).stream()).toList();
    }

    private List<String> uniqueIndexesOf(String collection) {
        return mongo.indexOps(collection).getIndexInfo().stream()
                .filter(index -> index.isUnique())
                .map(index -> index.getName())
                .toList();
    }
}
