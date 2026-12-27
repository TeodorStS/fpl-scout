package ie.teodor.fplscout.ingestion;

import static ie.teodor.fplscout.TestData.savedResponse;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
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
import ie.teodor.fplscout.domain.Position;
import ie.teodor.fplscout.domain.Season;
import ie.teodor.fplscout.fplclient.FplEndpoint;
import ie.teodor.fplscout.persistence.FixtureDocument;
import ie.teodor.fplscout.persistence.GameweekDocument;
import ie.teodor.fplscout.persistence.PlayerDocument;
import ie.teodor.fplscout.persistence.RawResponseDocument;
import ie.teodor.fplscout.persistence.RawResponseRepository;
import ie.teodor.fplscout.persistence.ScoringRulesDocument;
import ie.teodor.fplscout.persistence.SeasonDocument;
import ie.teodor.fplscout.persistence.SuppressedPlayerDocument;
import ie.teodor.fplscout.persistence.TeamDocument;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** The sync and the collector against a real MongoDB in Docker, with a fake FPL client. */
@Tag("integration")
@ExtendWith(OutputCaptureExtension.class)
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class ReferenceSyncIntegrationTest {

    private static final int SAKA = 223340;
    private static final int CHERKI = 466052;

    @Autowired
    RawCopyCleaner rawCopyCleaner;
    @Autowired
    MongoTemplate mongo;
    @Autowired
    RawResponseRepository rawResponses;
    @Autowired
    ReferenceSync sync;
    @Autowired
    RawBodySanitiser sanitiser;
    @Autowired
    SuppressedPlayerFilter filter;
    @Autowired
    JobRunner jobs;
    @Autowired
    PlayerRemoval removal;
    @Autowired
    RetentionJob retention;
    @Autowired
    SeasonResolver seasonResolver;
    @Autowired
    JsonMapper json;

    private final FakeFplClient client = new FakeFplClient();
    private ObjectNode bootstrap;
    private JsonNode fixtures;

    @BeforeEach
    void startEmpty() {
        // Empties the collections but keeps their indexes.
        Stream.of(RawResponseDocument.class, SeasonDocument.class, GameweekDocument.class, TeamDocument.class,
                PlayerDocument.class, FixtureDocument.class, SuppressedPlayerDocument.class, ScoringRulesDocument.class)
                .forEach(type -> mongo.remove(new Query(), type));
        bootstrap = (ObjectNode) json.readTree(savedResponse("bootstrap-static.json"));
        fixtures = json.readTree(savedResponse("fixtures.json"));
    }

    @Test
    void syncingTwiceChangesNothing() {
        storeBoth("2026-11-12", "2026-27");

        sync.run();
        List<Object> first = everything();
        sync.run();

        assertThat(everything()).isEqualTo(first).hasSize(1 + 38 + 20 + 5 + 380);
        assertThat(all(SeasonDocument.class)).containsExactly(new SeasonDocument("2026-27",
                Instant.parse("2026-08-21T17:30:00Z"), Season.Status.ACTIVE));
    }

    @Test
    void storesTheSeasonsScoringRulesAndKeepsThemWhenFplSendsNone() {
        storeBoth("2026-11-12", "2026-27");
        sync.run();
        bootstrap.remove("game_config");
        storeBoth("2026-11-13", "2026-27");
        sync.run();

        assertThat(all(ScoringRulesDocument.class)).singleElement().satisfies(stored -> {
            assertThat(stored.season()).isEqualTo("2026-27");
            assertThat(stored.rules().goal()).containsEntry(Position.MID, 5);
        });
        assertThat(all(PlayerDocument.class)).hasSize(5);
    }

    @Test
    void theUniqueIndexesExist() {
        assertThat(uniqueIndexesOf(TeamDocument.class)).containsExactly("season_code_unique");
        assertThat(uniqueIndexesOf(PlayerDocument.class)).containsExactly("season_code_unique");
        assertThat(uniqueIndexesOf(FixtureDocument.class)).containsExactly("season_fplId_unique");
    }

    @Test
    void aLaterGameweek1DeadlineStartsANewSeasonAndLeavesTheOldOneUntouched() {
        storeBoth("2026-11-12", "2026-27");
        sync.run();
        List<Object> oldSeason = everything();

        bootstrap = (ObjectNode) json.readTree(aYearLater(bootstrap));
        fixtures = json.readTree(aYearLater(fixtures));
        player(CHERKI).put("id", 1);
        storeBoth("2027-07-20", "2027-28");
        sync.run();

        assertThat(everything()).containsAll(oldSeason).hasSize(2 * oldSeason.size());
        assertThat(all(PlayerDocument.class)).filteredOn(player -> player.code() == CHERKI)
                .extracting(PlayerDocument::season, PlayerDocument::fplId)
                .containsExactlyInAnyOrder(tuple("2026-27", 399),
                        tuple("2027-28", 1));
    }

    @Test
    void doesNotMixFixturesFromAnotherSeasonWithANewBootstrap() {
        store(FplEndpoint.FIXTURES, "2026-11-12", "2026-27", fixtures);
        store(FplEndpoint.FIXTURES, "2027-07-19", null, fixtures);
        bootstrap = (ObjectNode) json.readTree(aYearLater(bootstrap));
        store(FplEndpoint.BOOTSTRAP, "2027-07-20", "2027-28", bootstrap);

        sync.run();

        assertThat(all(PlayerDocument.class)).hasSize(5);
        assertThat(all(FixtureDocument.class)).isEmpty();
    }

    @Test
    void doesNotTrustTheSeasonStoredWithOldFixtures() {
        // FPL switched bootstrap to the new season first, so that day's old fixtures got the new label.
        bootstrap = (ObjectNode) json.readTree(aYearLater(bootstrap));
        store(FplEndpoint.BOOTSTRAP, "2027-07-20", "2027-28", bootstrap);
        store(FplEndpoint.FIXTURES, "2027-07-20", "2027-28", fixtures);

        sync.run();

        assertThat(all(PlayerDocument.class)).hasSize(5);
        assertThat(all(FixtureDocument.class)).isEmpty();
    }

    @Test
    void usesFixturesStoredWithoutASeason() {
        store(FplEndpoint.BOOTSTRAP, "2026-11-11", "2026-27", bootstrap);
        store(FplEndpoint.FIXTURES, "2026-11-12", null, fixtures);

        sync.run();

        assertThat(all(FixtureDocument.class)).hasSize(380).allMatch(fixture -> fixture.season().equals("2026-27"));
    }

    @Test
    void aTransferOrANewPositionUpdatesTheSameDocument() {
        storeBoth("2026-11-12", "2026-27");
        sync.run();
        String documentId = stored(CHERKI).id();

        player(CHERKI).put("team", 1).put("element_type", 4);
        storeBoth("2026-11-13", "2026-27");
        sync.run();

        assertThat(all(PlayerDocument.class)).hasSize(5);
        assertThat(stored(CHERKI)).isEqualTo(
                new PlayerDocument(documentId, "2026-27", CHERKI, 399, "Cherki", 3, Position.FWD));
    }

    @Test
    void aPlayerWhoLeavesTheGameStaysStored() {
        storeBoth("2026-11-12", "2026-27");
        sync.run();

        bootstrap.withArray("elements").remove(0);
        storeBoth("2026-11-13", "2026-27");
        sync.run();

        assertThat(all(PlayerDocument.class)).hasSize(5);
    }

    @Test
    void aPostponedFixtureLosesItsGameweekAndLaterGetsANewOne() {
        ObjectNode fixture = (ObjectNode) fixtures.get(379);
        fixture.putNull("event").putNull("kickoff_time");
        storeBoth("2026-11-12", "2026-27");
        sync.run();
        assertThat(lastFixture().gameweek()).isNull();
        assertThat(lastFixture().kickoff()).isNull();

        fixture.put("event", 30).put("kickoff_time", "2027-03-10T19:45:00Z");
        storeBoth("2026-11-13", "2026-27");
        sync.run();

        assertThat(lastFixture().gameweek()).isEqualTo(30);
        assertThat(lastFixture().kickoff()).isEqualTo(Instant.parse("2027-03-10T19:45:00Z"));
        assertThat(all(FixtureDocument.class)).hasSize(380);
    }

    @Test
    void aSuppressedPlayerIsNeverStored() {
        mongo.insert(new SuppressedPlayerDocument(CHERKI));
        storeBoth("2026-11-12", "2026-27");

        sync.run();

        assertThat(all(PlayerDocument.class)).hasSize(4).noneMatch(player -> player.code() == CHERKI);
    }

    @Test
    void aMistypedSuppressionIsReportedAndDoesNotHoldUpTheOthers(CapturedOutput output) {
        mongo.getCollection("suppressed_players").insertMany(List.of(
                new Document("_id", "abc"), new Document("_id", (double) CHERKI), new Document("_id", (long) SAKA)));
        storeBoth("2026-11-12", "2026-27");

        sync.run();

        assertThat(all(PlayerDocument.class)).hasSize(3)
                .noneMatch(player -> player.code() == CHERKI || player.code() == SAKA);
        assertThat(output).contains("suppressed_players has an entry whose _id is not a whole number");
    }

    @Test
    void suppressingAStoredPlayerRemovesThemEvenWhenTheNewDataIsBad() {
        storeBoth("2026-11-12", "2026-27");
        sync.run();
        mongo.insert(new SuppressedPlayerDocument(CHERKI));
        player(SAKA).put("element_type", 9);
        storeBoth("2026-11-13", "2026-27");

        assertThatThrownBy(sync::run).isInstanceOf(ReferenceDataException.class);

        assertThat(all(PlayerDocument.class)).hasSize(4).noneMatch(player -> player.code() == CHERKI);
    }

    @Test
    void aBadRowLeavesTheStoredDataAlone() {
        storeBoth("2026-11-12", "2026-27");
        sync.run();
        List<Object> before = everything();

        // A good change and a bad one together: neither may be written.
        player(CHERKI).put("team", 1);
        ((ObjectNode) fixtures.get(379)).put("team_h", 99);
        storeBoth("2026-11-13", "2026-27");

        assertThatThrownBy(sync::run).hasMessage("fixture 380 has unknown team id 99");
        assertThat(everything()).isEqualTo(before);
    }

    @Test
    void fallsBackToAnOlderCopyWhenTheNewestCannotBeRead() {
        storeBoth("2026-11-11", "2026-27");
        store(FplEndpoint.BOOTSTRAP, "2026-11-12", null, json.readTree("{\"events\":\"changed shape\"}"));
        store(FplEndpoint.FIXTURES, "2026-11-12", null, json.readTree("{\"changed\":\"shape\"}"));

        sync.run();

        assertThat(everything()).hasSize(1 + 38 + 20 + 5 + 380);
    }

    @Test
    void doesNothingWithoutAnyCopy() {
        sync.run();

        assertThat(everything()).isEmpty();
    }

    @Test
    void startingBeforeNineSyncsYesterdaysCopyWithoutCallingFpl() {
        storeBoth("2026-11-11", "2026-27");

        collectAt("2026-11-12T08:00:00Z");

        assertThat(client.calls).isEmpty();
        assertThat(all(PlayerDocument.class)).hasSize(5);
    }

    @Test
    void startingAfterNineFetchesWhatTodayIsMissingAndLaterRunsDoNotCallFpl() {
        serve(FplEndpoint.BOOTSTRAP, bootstrap);
        collectAt("2026-11-12T14:20:00Z");
        assertThat(client.calls).containsExactly(FplEndpoint.BOOTSTRAP, FplEndpoint.FIXTURES);
        assertThat(all(PlayerDocument.class)).hasSize(5);
        assertThat(all(FixtureDocument.class)).isEmpty();

        // The fixtures call failed, so only that one is repeated an hour later.
        serve(FplEndpoint.FIXTURES, fixtures);
        client.calls.clear();
        collectAt("2026-11-12T15:00:00Z");
        assertThat(client.calls).containsExactly(FplEndpoint.FIXTURES);
        assertThat(all(FixtureDocument.class)).hasSize(380);

        client.calls.clear();
        collectAt("2026-11-12T16:00:00Z");
        assertThat(client.calls).isEmpty();
    }

    @Test
    void startingAfterNineWithTodaysCopySyncsWithoutCallingFpl() {
        storeBoth("2026-11-12", "2026-27");

        collectAt("2026-11-12T14:20:00Z");

        assertThat(client.calls).isEmpty();
        assertThat(all(PlayerDocument.class)).hasSize(5);
    }

    private void collectAt(String instant) {
        Clock clock = Clock.fixed(Instant.parse(instant), ZoneOffset.UTC);
        RawArchiveJob archive = new RawArchiveJob(client, sanitiser, filter, seasonResolver, rawResponses, json, clock);
        SnapshotRebuild noSnapshots = mock();
        MatchStatSync noMatchStats = mock();
        when(noSnapshots.run()).thenReturn(JobResult.NOTHING_TO_DO);
        ScoutJob noLists = mock();
        when(noMatchStats.run()).thenReturn(JobResult.NOTHING_TO_DO);
        when(noLists.finalList()).thenReturn(JobResult.NOTHING_TO_DO);
        when(noLists.earlyList()).thenReturn(JobResult.NOTHING_TO_DO);
        new DataCollector(jobs, rawCopyCleaner, removal, archive, sync, noSnapshots, noMatchStats, noLists,
                retention, mock(), clock).collect();
    }

    private void serve(FplEndpoint endpoint, JsonNode body) {
        client.bodies.put(endpoint, json.writeValueAsBytes(body));
    }

    private void storeBoth(String day, String season) {
        store(FplEndpoint.BOOTSTRAP, day, season, bootstrap);
        store(FplEndpoint.FIXTURES, day, season, fixtures);
    }

    private void store(FplEndpoint endpoint, String day, String season, JsonNode body) {
        rawResponses.insert(RawResponseDocument.of(endpoint.id(), season, 10, Instant.parse(day + "T09:00:00Z"),
                json.writeValueAsBytes(body)));
    }

    private byte[] aYearLater(JsonNode body) {
        return json.writeValueAsString(body).replace("\"2027-", "\"2028-").replace("\"2026-", "\"2027-")
                .getBytes(UTF_8);
    }

    private ObjectNode player(int code) {
        for (JsonNode element : bootstrap.get("elements")) {
            if (element.get("code").asInt() == code) {
                return (ObjectNode) element;
            }
        }
        throw new AssertionError("no player " + code);
    }

    private PlayerDocument stored(int code) {
        return all(PlayerDocument.class).stream().filter(player -> player.code() == code).findFirst().orElseThrow();
    }

    private FixtureDocument lastFixture() {
        return all(FixtureDocument.class).stream().filter(fixture -> fixture.fplId() == 380).findFirst().orElseThrow();
    }

    private <D> List<D> all(Class<D> type) {
        return mongo.findAll(type);
    }

    /** All reference documents, MongoDB ids included. */
    private List<Object> everything() {
        return Stream.of(SeasonDocument.class, GameweekDocument.class, TeamDocument.class, PlayerDocument.class,
                        FixtureDocument.class)
                .<Object>flatMap(type -> all(type).stream())
                .toList();
    }

    private List<String> uniqueIndexesOf(Class<?> type) {
        return mongo.indexOps(type).getIndexInfo().stream()
                .filter(index -> index.isUnique())
                .map(index -> index.getName())
                .toList();
    }
}
