package ie.teodor.fplscout.ingestion;

import static ie.teodor.fplscout.TestData.savedResponse;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.data.mongodb.core.query.Criteria.where;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import ie.teodor.fplscout.TestcontainersConfiguration;
import ie.teodor.fplscout.domain.FixtureSnapshot;
import ie.teodor.fplscout.domain.PlayerSnapshot;
import ie.teodor.fplscout.domain.Position;
import ie.teodor.fplscout.domain.SnapshotSource;
import ie.teodor.fplscout.fplclient.FplEndpoint;
import ie.teodor.fplscout.persistence.IngestionRunDocument;
import ie.teodor.fplscout.persistence.IngestionRunDocument.Status;
import ie.teodor.fplscout.persistence.IngestionRunRepository;
import ie.teodor.fplscout.persistence.OldPlayerData;
import ie.teodor.fplscout.persistence.RawResponseDocument;
import ie.teodor.fplscout.persistence.RawResponseRepository;
import ie.teodor.fplscout.persistence.SnapshotStore;
import ie.teodor.fplscout.persistence.SuppressedPlayerDocument;
import ie.teodor.fplscout.persistence.SuppressedPlayerDocument.Known;
import ie.teodor.fplscout.persistence.SuppressedPlayers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Snapshots, removal and retention against a real MongoDB in Docker, with a fake FPL client. In the
 * saved responses gameweek 10 is current and gameweek 11 is next.
 */
@Tag("integration")
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class SnapshotIntegrationTest {

    private static final int SAKA = 223340;
    private static final int HAALAND = 223094;
    private static final int HAALAND_ID = 411;

    @Autowired
    MongoTemplate mongo;
    @Autowired
    RawResponseRepository rawResponses;
    @Autowired
    IngestionRunRepository runs;
    @Autowired
    SnapshotStore store;
    @Autowired
    OldPlayerData oldPlayerData;
    @Autowired
    SuppressedPlayers suppressedPlayers;
    @Autowired
    SuppressedPlayerFilter filter;
    @Autowired
    PlayerRemoval removal;
    @Autowired
    DataCleaner cleaner;
    @Autowired
    RawBodySanitiser sanitiser;
    @Autowired
    SeasonResolver seasonResolver;
    @Autowired
    SnapshotBuilder builder;
    @Autowired
    RawCopies rawCopies;
    @Autowired
    ReferenceSync referenceSync;
    @Autowired
    JsonMapper json;

    private final FakeFplClient client = new FakeFplClient();
    private final AlertClient alerts = mock();
    private final ScoutJob scoutJob = mock();
    private final MovableClock clock = new MovableClock();
    private DeadlineCapture capture;
    private ObjectNode bootstrap;
    private ArrayNode fixtures;
    private Instant deadline;

    @BeforeEach
    void theDailyCopiesOfTheDayBeforeAreStored() {
        // Empties the collections but keeps their indexes.
        Stream.of("raw_responses", "suppressed_players", "gameweeks", "players", "gameweek_snapshots",
                "fixture_snapshots", "ingestion_runs", "player_match_stats", "team_match_stats", "scout_runs",
                "predictions").forEach(name -> mongo.remove(new Query(), name));
        bootstrap = (ObjectNode) json.readTree(savedResponse("bootstrap-static.json"));
        fixtures = (ArrayNode) json.readTree(savedResponse("fixtures.json"));
        deadline = Instant.parse(gameweek11().get("deadline_time").asString());
        capture = new DeadlineCapture(client, sanitiser, filter, rawResponses, seasonResolver, builder, store,
                scoutJob, new JobRunner(runs, clock), alerts, json, clock);
        when(scoutJob.finalList()).thenReturn(JobResult.NOTHING_TO_DO);
        serve();
        storeDailyCopies(deadline.minus(Duration.ofDays(1)));
        referenceSync.run();
    }

    @Test
    void aFailedFinalListIsTriedAgainWithoutAnotherSnapshot() {
        when(scoutJob.finalList()).thenThrow(new IllegalStateException()).thenThrow(new IllegalStateException())
                .thenReturn(JobResult.ok(Map.of("players", 5)));

        checkAt(Duration.ofMinutes(60));
        verifyNoInteractions(alerts);
        checkAt(Duration.ofMinutes(30));
        verify(alerts).fail("The final list before the deadline is failing");
        checkAt(Duration.ofMinutes(25));

        verify(alerts).ok();
        verify(scoutJob, times(3)).finalList();
        assertThat(client.calls).hasSize(2);
    }

    @Test
    void withoutASnapshotThereIsNoFinalList() {
        client.bodies.clear();

        checkAt(Duration.ofMinutes(60));

        verifyNoInteractions(scoutJob);
    }

    @Test
    void takesOneSnapshotInTheLastHourAndThenNothingMore() {
        checkAt(Duration.ofMinutes(65));
        assertThat(client.calls).isEmpty();

        checkAt(Duration.ofMinutes(60));
        checkAt(Duration.ofMinutes(55));

        assertThat(client.calls).containsExactly(FplEndpoint.BOOTSTRAP, FplEndpoint.FIXTURES);
        assertThat(players()).hasSize(5).allMatch(row -> row.gameweek() == 11
                && row.source() == SnapshotSource.DEADLINE && row.deadline().equals(deadline));
        assertThat(player(SAKA)).satisfies(saka -> {
            assertThat(saka.position()).isEqualTo(Position.MID);
            assertThat(saka.teamCode()).isEqualTo(3);
            assertThat(saka.priceTenths()).isEqualTo(94);
            assertThat(saka.ownershipPct()).isEqualTo(5.5);
            assertThat(saka.status()).isEqualTo("i");
            assertThat(saka.transfersOutEvent()).isEqualTo(28455);
            assertThat(saka.penaltiesOrder()).isEqualTo(1);
        });
        assertThat(fixtureSnapshots()).singleElement().satisfies(snapshot ->
                assertThat(snapshot.matches()).hasSize(280).noneMatch(match -> match.gameweek() <= 10));
        assertThat(runs.findAll()).singleElement().satisfies(run -> {
            assertThat(run.status()).isEqualTo(Status.OK);
            assertThat(run.counts()).containsEntry("players", 5);
        });
        assertThat(rawResponses.findAll()).extracting(RawResponseDocument::endpoint).contains(
                "bootstrap-static", "fixtures", "deadline-11-bootstrap-static", "deadline-11-fixtures");
        verifyNoInteractions(alerts);
    }

    @Test
    void aFailureIsTriedAgainAndOnlyALateOneRaisesAnAlert() {
        client.bodies.remove(FplEndpoint.FIXTURES);
        checkAt(Duration.ofMinutes(60));
        checkAt(Duration.ofMinutes(35));
        verify(alerts, never()).fail(anyString());

        checkAt(Duration.ofMinutes(30));
        verify(alerts).fail("The capture before the deadline is failing");
        assertThat(players()).isEmpty();

        serve();
        checkAt(Duration.ofMinutes(25));
        assertThat(players()).hasSize(5);
        verify(alerts, times(1)).ok();
        assertThat(runs.findAll()).extracting(IngestionRunDocument::status)
                .containsExactly(Status.FAILED, Status.FAILED, Status.FAILED, Status.OK);
    }

    @Test
    void anAnswerThatArrivesAfterTheDeadlineIsNeverASnapshot() {
        clock.now = deadline.minusSeconds(30);
        client.onCall = () -> clock.now = clock.now.plusSeconds(20);

        capture.check();

        assertThat(players()).isEmpty();
        assertThat(runs.findAll()).singleElement().satisfies(run ->
                assertThat(run.error()).isEqualTo("the deadline of gameweek 11 has passed"));
    }

    @Test
    void numbersFplHasAlreadyResetForTheNextGameweekAreRefused() {
        gameweek11().put("is_next", false).put("is_current", true);
        serve();

        checkAt(Duration.ofMinutes(10));

        assertThat(players()).isEmpty();
    }

    @Test
    void followsADeadlineThatFplHasMoved() {
        Instant moved = deadline.plus(Duration.ofHours(3));
        gameweek11().put("deadline_time", moved.toString());
        serve();

        checkAt(Duration.ofMinutes(60));
        assertThat(players()).isEmpty();
        checkAt(Duration.ofMinutes(55));
        assertThat(client.calls).hasSize(2);

        // The hourly run at the old deadline must not bring it back from the morning's copy.
        clock.now = deadline;
        referenceSync.run();
        assertThat(rebuild()).isEqualTo(JobResult.NOTHING_TO_DO);

        clock.now = moved.minus(Duration.ofMinutes(60));
        capture.check();
        assertThat(players()).hasSize(5).allMatch(row -> row.deadline().equals(moved)
                && row.source() == SnapshotSource.DEADLINE);
        verifyNoInteractions(alerts);
    }

    @Test
    void afterAMissedDeadlineTheNewestEarlierCopyIsUsed() {
        // Fetched after the deadline, with a new price: it must not be used.
        element(SAKA).put("now_cost", 200);
        gameweek11().put("is_next", false).put("is_current", true);
        storeDailyCopies(deadline.plus(Duration.ofMinutes(20)));
        clock.now = deadline.plus(Duration.ofMinutes(30));

        JobResult result = rebuild();
        JobResult again = rebuild();

        assertThat(result).isEqualTo(JobResult.ok(Map.of("gameweeksRebuilt", 1)));
        assertThat(again).isEqualTo(JobResult.NOTHING_TO_DO);
        assertThat(players()).hasSize(5).allMatch(row -> row.source() == SnapshotSource.DAILY && row.gameweek() == 11);
        assertThat(player(SAKA).priceTenths()).isEqualTo(94);
        assertThat(fixtureSnapshots()).singleElement().satisfies(snapshot ->
                assertThat(snapshot.matches()).hasSize(280));
    }

    @Test
    void aCompleteSnapshotIsNeverReplaced() {
        checkAt(Duration.ofMinutes(60));
        List<PlayerSnapshot> before = players();
        clock.now = deadline.plus(Duration.ofMinutes(30));

        assertThat(rebuild()).isEqualTo(JobResult.NOTHING_TO_DO);

        assertThat(players()).isEqualTo(before);
    }

    @Test
    void aGapIsReportedForADayAndOlderOnesAreAccepted() {
        rawResponses.deleteAll();
        gameweek11().put("is_next", false).put("is_current", true);
        storeDailyCopies(deadline.plus(Duration.ofMinutes(20)));

        clock.now = deadline.plus(Duration.ofHours(1));
        assertThat(rebuild().problem()).isEqualTo("no snapshot of gameweek [11]");

        clock.now = deadline.plus(Duration.ofHours(25));
        assertThat(rebuild()).isEqualTo(JobResult.NOTHING_TO_DO);
    }

    @Test
    void aSuppressedPlayerLeavesTheSnapshotsAndEveryRawCopy() {
        ((ObjectNode) bootstrap.get("events").get(9)).putObject("top_element_info").put("id", HAALAND_ID);
        serve();
        checkAt(Duration.ofMinutes(60));
        rawResponses.insert(RawResponseDocument.of("event-live-10", "2026-27", 10, deadline,
                savedResponse("event-live-10.json")));
        assertThat(copiesNamingHaaland()).isNotEmpty();
        mongo.insert(new SuppressedPlayerDocument(HAALAND));

        JobResult first = removal.run();
        JobResult second = removal.run();

        assertThat(first.counts()).containsEntry("snapshotRowsDeleted", 1);
        assertThat(second).isEqualTo(JobResult.NOTHING_TO_DO);
        assertThat(players()).hasSize(4).noneMatch(row -> row.playerCode() == HAALAND);
        assertThat(copiesNamingHaaland()).isEmpty();
        assertThat(suppressedPlayers.all()).containsExactly(
                new SuppressedPlayerDocument(HAALAND, Map.of("2026-27", new Known(HAALAND_ID, 43)), true));
        // The others are still there.
        assertThat(rawCopies.newest().orElseThrow().bootstrap().elements()).hasSize(4);
    }

    @Test
    void aSuppressedPlayerFromAnOldBackupIsRemovedAgain() {
        checkAt(Duration.ofMinutes(60));
        List<PlayerSnapshot> oldRows = players();
        List<RawResponseDocument> oldCopies = rawResponses.findAll();
        mongo.insert(new SuppressedPlayerDocument(HAALAND));
        removal.run();

        // What ops/restore.sh does: the old data is back, and the list says that the copies aren't clean.
        Stream.of("gameweek_snapshots", "raw_responses").forEach(name -> mongo.remove(new Query(), name));
        mongo.insert(oldRows, "gameweek_snapshots");
        rawResponses.insert(oldCopies);
        mongo.updateMulti(new Query(), new Update().unset("rawCopiesCleaned"), "suppressed_players");
        assertThat(copiesNamingHaaland()).isNotEmpty();
        removal.run();

        assertThat(players()).hasSize(4).noneMatch(row -> row.playerCode() == HAALAND);
        assertThat(copiesNamingHaaland()).isEmpty();
    }

    @Test
    void copiesFromBeforeAFieldWasBannedAreCleanedOnce() {
        long copies = rawResponses.count();
        String old = "{\"elements\":[{\"id\":1,\"birth_date\":\"1999-01-01\",\"region\":73,\"now_cost\":75}]}";
        RawResponseDocument copy = rawResponses.insert(RawResponseDocument.of("bootstrap-static", "2026-27", 1,
                deadline.minus(Duration.ofDays(30)), old.getBytes(UTF_8)));
        mongo.updateFirst(new Query(where("_id").is(copy.id())), new Update().unset("cleanedWith"), "raw_responses");
        RawCopyCleaner copyCleaner = new RawCopyCleaner(rawResponses, sanitiser);

        assertThat(copyCleaner.run().counts()).containsEntry("rawCopiesCleanedAgain", 1);
        assertThat(copyCleaner.run()).isEqualTo(JobResult.NOTHING_TO_DO);

        assertThat(new String(rawResponses.findById(copy.id()).orElseThrow().body(), UTF_8))
                .isEqualTo("{\"elements\":[{\"id\":1,\"now_cost\":75}]}");
        assertThat(rawResponses.count()).isEqualTo(copies + 1);
    }

    @Test
    void newCopiesAreStoredWithoutASuppressedPlayer() {
        mongo.insert(new SuppressedPlayerDocument(HAALAND));
        removal.run();

        checkAt(Duration.ofMinutes(60));

        assertThat(players()).hasSize(4);
        assertThat(copiesNamingHaaland()).isEmpty();
    }

    @Test
    void deletesWhatIsOlderThanTwelveMonthsAndKeepsTheRest() {
        checkAt(Duration.ofMinutes(60));
        clock.now = deadline.minus(Duration.ofDays(1)).atZone(ZoneOffset.UTC).plusMonths(12).toInstant();
        RetentionJob retention = new RetentionJob(rawResponses, runs, oldPlayerData, clock);
        assertThat(retention.run()).isEqualTo(JobResult.NOTHING_TO_DO);

        clock.now = clock.now.plusSeconds(1);
        assertThat(retention.run().counts()).containsEntry("rawCopiesDeleted", 2).containsEntry("runRecordsDeleted", 0);

        assertThat(rawResponses.findAll()).extracting(RawResponseDocument::endpoint)
                .containsExactlyInAnyOrder("deadline-11-bootstrap-static", "deadline-11-fixtures");
        assertThat(players()).hasSize(5);
    }

    @Test
    void deletesPlayerDataOlderThanTwoYearsAndKeepsTheRest() {
        checkAt(Duration.ofMinutes(60));
        mongo.insert(new SuppressedPlayerDocument(SAKA));
        Instant old = deadline.minusSeconds(1);
        for (Instant moment : List.of(old, deadline)) {
            mongo.insert(new Document("season", "2026-27").append("playerCode", 1).append("fixtureId", moment.hashCode())
                    .append("kickoff", moment), "player_match_stats");
            mongo.insert(new Document("season", "2026-27").append("teamCode", 1).append("fixtureId", moment.hashCode())
                    .append("kickoff", moment), "team_match_stats");
            mongo.insert(new Document("season", "2026-27").append("gameweek", moment.hashCode())
                    .append("deadline", moment), "scout_runs");
            mongo.insert(new Document("season", "2026-27").append("gameweek", moment.hashCode())
                    .append("generatedAt", moment), "predictions");
        }
        mongo.insert(new Document("season", "2025-26").append("number", 38).append("deadline", old), "gameweeks");
        mongo.insert(new Document("season", "2025-26").append("code", SAKA), "players");
        RetentionJob retention = new RetentionJob(rawResponses, runs, oldPlayerData, clock);

        clock.now = deadline.atZone(ZoneOffset.UTC).plusYears(2).toInstant();
        assertThat(retention.run().counts()).containsEntry("matchRowsDeleted", 1).containsEntry("listsDeleted", 1)
                .containsEntry("oldPredictionsDeleted", 1).containsEntry("namesDeleted", 1)
                .doesNotContainKey("oldSnapshotRowsDeleted");
        assertThat(players()).hasSize(5);
        assertThat(mongo.count(new Query(), "team_match_stats")).isEqualTo(2);

        clock.now = clock.now.plusSeconds(1);
        assertThat(retention.run().counts()).containsEntry("oldSnapshotRowsDeleted", 5);
        assertThat(players()).isEmpty();
        // Without it, the rebuild would make the deleted snapshot again.
        assertThat(fixtureSnapshots()).hasSize(1);
        // The season isn't over, so its names stay. An objection never expires.
        assertThat(mongo.count(new Query(), "players")).isPositive();
        assertThat(suppressedPlayers.codes()).containsExactly(SAKA);
    }

    @Test
    void deletingGoesOnWhileCollectingIsOff() {
        checkAt(Duration.ofMinutes(60));
        mongo.insert(new Document("season", "2026-27").append("playerCode", HAALAND).append("fixtureId", 1)
                .append("kickoff", deadline), "player_match_stats");
        mongo.insert(new SuppressedPlayerDocument(HAALAND));
        rawResponses.insert(RawResponseDocument.of("fixtures", "2024-25", null,
                Instant.now().minus(Duration.ofDays(400)), savedResponse("fixtures.json")));
        long copies = rawResponses.count();

        // The app of this test runs with collecting off, so this is the bean that such an app has.
        cleaner.clean();

        assertThat(players()).hasSize(4).noneMatch(row -> row.playerCode() == HAALAND);
        assertThat(copiesNamingHaaland()).isEmpty();
        assertThat(mongo.count(new Query(), "player_match_stats")).isZero();
        assertThat(mongo.count(new Query(where("code").is(HAALAND)), "players")).isZero();
        assertThat(mongo.count(new Query(), "players")).isEqualTo(4);
        assertThat(rawResponses.count()).isEqualTo(copies - 1);
    }

    @Test
    void theUniqueIndexesExist() {
        assertThat(uniqueIndexesOf("gameweek_snapshots")).containsExactly("season_gameweek_player_unique");
        assertThat(uniqueIndexesOf("fixture_snapshots")).containsExactly("season_gameweek_unique");
        assertThat(uniqueIndexesOf("gameweeks")).containsExactly("season_number_unique");
    }

    @Test
    void anUnreachableDatabaseForTheRunLogDoesNotStopAJob() {
        IngestionRunRepository broken = mock(IngestionRunRepository.class, call -> {
            throw new IllegalStateException();
        });

        assertThatCode(() -> new JobRunner(broken, clock).run("Job", () -> JobResult.ok(Map.of("rows", 1))))
                .doesNotThrowAnyException();
    }

    private void checkAt(Duration beforeDeadline) {
        clock.now = deadline.minus(beforeDeadline);
        capture.check();
    }

    private JobResult rebuild() {
        return new SnapshotRebuild(rawCopies, builder, store, clock).run();
    }

    private void serve() {
        client.bodies.put(FplEndpoint.BOOTSTRAP, json.writeValueAsBytes(bootstrap));
        client.bodies.put(FplEndpoint.FIXTURES, json.writeValueAsBytes(fixtures));
    }

    private void storeDailyCopies(Instant fetchedAt) {
        rawResponses.insert(RawResponseDocument.of("bootstrap-static", "2026-27", 10, fetchedAt,
                json.writeValueAsBytes(bootstrap)));
        rawResponses.insert(RawResponseDocument.of("fixtures", "2026-27", 10, fetchedAt,
                json.writeValueAsBytes(fixtures)));
    }

    /** Copies with Haaland's id in one of the places where FPL puts one. */
    private List<String> copiesNamingHaaland() {
        return rawResponses.findAll().stream().filter(copy -> namesHaaland(json.readTree(copy.body())))
                .map(RawResponseDocument::endpoint).toList();
    }

    private static boolean namesHaaland(JsonNode root) {
        if (root.isArray()) {
            return root.findValues("element").stream().anyMatch(id -> id.asInt() == HAALAND_ID);
        }
        return root.get("elements").findValues("id").stream().anyMatch(id -> id.asInt() == HAALAND_ID)
                || Stream.of("most_selected", "most_captained", "most_vice_captained", "most_transferred_in",
                        "top_element").flatMap(field -> root.findValues(field).stream())
                        .anyMatch(id -> id.asInt() == HAALAND_ID)
                || root.findValues("top_element_info").stream()
                        .anyMatch(info -> info.path("id").asInt(-1) == HAALAND_ID);
    }

    private ObjectNode gameweek11() {
        return (ObjectNode) bootstrap.get("events").get(10);
    }

    private ObjectNode element(int code) {
        for (JsonNode element : bootstrap.get("elements")) {
            if (element.get("code").asInt() == code) {
                return (ObjectNode) element;
            }
        }
        throw new AssertionError("no player " + code);
    }

    private PlayerSnapshot player(int code) {
        return players().stream().filter(row -> row.playerCode() == code).findFirst().orElseThrow();
    }

    private List<PlayerSnapshot> players() {
        return mongo.findAll(PlayerSnapshot.class, "gameweek_snapshots");
    }

    private List<FixtureSnapshot> fixtureSnapshots() {
        return mongo.findAll(FixtureSnapshot.class, "fixture_snapshots");
    }

    private List<String> uniqueIndexesOf(String collection) {
        return mongo.indexOps(collection).getIndexInfo().stream()
                .filter(index -> index.isUnique())
                .map(index -> index.getName())
                .toList();
    }

    private static class MovableClock extends Clock {

        private Instant now;

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            throw new UnsupportedOperationException();
        }
    }
}
