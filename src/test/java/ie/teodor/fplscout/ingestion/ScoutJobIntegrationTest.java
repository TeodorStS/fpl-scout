package ie.teodor.fplscout.ingestion;

import static ie.teodor.fplscout.TestData.savedResponse;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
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

import ie.teodor.fplscout.TestcontainersConfiguration;
import ie.teodor.fplscout.domain.PlayerMatchStat;
import ie.teodor.fplscout.persistence.MongoGameweekViews;
import ie.teodor.fplscout.persistence.RawResponseDocument;
import ie.teodor.fplscout.persistence.RawResponseRepository;
import ie.teodor.fplscout.persistence.ScoutRunStore;
import ie.teodor.fplscout.persistence.SnapshotStore;
import ie.teodor.fplscout.persistence.SuppressedPlayerDocument;
import ie.teodor.fplscout.persistence.SuppressedPlayers;
import ie.teodor.fplscout.scoring.ModelParameters;
import ie.teodor.fplscout.scoring.Prediction;
import ie.teodor.fplscout.scoring.ScoredPlayer;
import ie.teodor.fplscout.scoring.ScoutRun;
import ie.teodor.fplscout.scoring.ScoutRun.Type;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** Early and final lists against a real MongoDB in Docker. Gameweek 11 is next in the saved responses. */
@Tag("integration")
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class ScoutJobIntegrationTest {

    private static final String SEASON = "2026-27";
    private static final int SAKA = 223340;
    private static final int CHERKI = 466052;

    @Autowired
    MongoTemplate mongo;
    @Autowired
    RawResponseRepository rawResponses;
    @Autowired
    SnapshotStore snapshots;
    @Autowired
    RawCopies rawCopies;
    @Autowired
    SnapshotBuilder builder;
    @Autowired
    MongoGameweekViews views;
    @Autowired
    SuppressedPlayers suppressedPlayers;
    @Autowired
    ScoutRunStore store;
    @Autowired
    ReferenceSync referenceSync;
    @Autowired
    PlayerRemoval removal;
    @Autowired
    JsonMapper json;

    private ObjectNode bootstrap;
    private Instant deadline;

    /** Two midfielders with four matches each, so there is someone to compare with. */
    @BeforeEach
    void twoMidfieldersHavePlayed() {
        Stream.of("raw_responses", "suppressed_players", "gameweeks", "players", "gameweek_snapshots",
                "fixture_snapshots", "player_match_stats", "team_match_stats", "scoring_rules", "scout_runs", "predictions")
                .forEach(name -> mongo.remove(new Query(), name));
        bootstrap = (ObjectNode) json.readTree(savedResponse("bootstrap-static.json"));
        deadline = Instant.parse(event(11).get("deadline_time").asString());
        for (JsonNode element : bootstrap.get("elements")) {
            ((ObjectNode) element).put("status", "a").putNull("chance_of_playing_next_round");
        }
        storeCopies(deadline.minus(Duration.ofDays(2)));
        referenceSync.run();
        for (int match = 1; match <= 4; match++) {
            mongo.insert(played(SAKA, 3, match, 0.5), "player_match_stats");
            mongo.insert(played(CHERKI, 43, match, 0.1), "player_match_stats");
        }
    }

    @Test
    void theEarlyListIsReplacedOnlyWhenSomethingChanged() {
        Instant monday = deadline.minus(Duration.ofDays(2));
        assertThat(jobAt(monday).earlyList().counts()).containsEntry("players", 2);
        assertThat(jobAt(monday.plusSeconds(3600)).earlyList()).isEqualTo(JobResult.NOTHING_TO_DO);
        assertThat(runs()).singleElement().satisfies(run -> {
            assertThat(run.type()).isEqualTo(Type.EARLY);
            assertThat(run.gameweek()).isEqualTo(11);
            assertThat(run.late()).isFalse();
            assertThat(run.picks()).extracting(ScoredPlayer::playerCode).containsExactlyInAnyOrder(SAKA, CHERKI);
        });

        Instant tuesday = deadline.minus(Duration.ofDays(1));
        storeCopies(tuesday);
        jobAt(tuesday).earlyList();

        assertThat(runs()).singleElement().satisfies(run -> assertThat(run.dataAsOf()).isEqualTo(tuesday));
    }

    @Test
    void theFinalListIsWrittenOnceAndEndsTheEarlyOnes() {
        jobAt(deadline.minus(Duration.ofDays(2))).earlyList();
        takeSnapshot(deadline.minus(Duration.ofMinutes(50)));
        Instant inTime = deadline.minus(Duration.ofMinutes(49));

        assertThat(jobAt(inTime).finalList().counts()).containsEntry("players", 2);
        assertThat(jobAt(inTime.plusSeconds(300)).finalList()).isEqualTo(JobResult.NOTHING_TO_DO);
        assertThat(jobAt(inTime.plusSeconds(300)).earlyList()).isEqualTo(JobResult.NOTHING_TO_DO);

        ScoutRun stored = store.find(SEASON, 11, Type.FINAL).orElseThrow();
        assertThat(stored.generatedAt()).isEqualTo(inTime);
        assertThat(stored.late()).isFalse();
        assertThat(store.latest()).contains(stored);
        assertThatThrownBy(() -> store.insertFinal(stored, List.of())).isInstanceOf(IllegalStateException.class);
        assertThat(runs()).as("the early list is gone").hasSize(1);
        assertThat(predictions()).as("still there after the refused one").isNotEmpty();
    }

    @Test
    void aFinalListKeepsAPredictionForEveryPlayerAndMatch() {
        jobAt(deadline.minus(Duration.ofDays(2))).earlyList();
        assertThat(predictions()).isEmpty();

        takeSnapshot(deadline.minus(Duration.ofMinutes(50)));
        // Left over from a write that was interrupted.
        mongo.insert(new Document("season", SEASON).append("gameweek", 11).append("playerCode", 1), "predictions");
        Instant inTime = deadline.minus(Duration.ofMinutes(49));
        jobAt(inTime).finalList();

        // Five players, also those without enough matches for the list, with four matches each.
        assertThat(predictions()).hasSize(20).allMatch(row -> row.gameweek() == 11
                && row.generatedAt().equals(inTime) && row.modelVersion().equals(ModelParameters.DEFAULT.version()));
        ScoredPlayer saka = store.latest().orElseThrow().picks().stream()
                .filter(pick -> pick.playerCode() == SAKA).findFirst().orElseThrow();
        List<Prediction> rows = predictions().stream().filter(row -> row.playerCode() == SAKA).toList();
        assertThat(rows.stream().mapToDouble(Prediction::points).sum())
                .isCloseTo(saka.projectedPoints(), within(1e-9));
        assertThat(rows).allSatisfy(row -> {
            assertThat(row.starts()).isBetween(row.reaches60(), 1.0);
            assertThat(row.minutes()).isPositive();
            assertThat(row.goals()).isPositive();
            assertThat(row.cleanSheet()).isBetween(0.0, 1.0);
        });
    }

    @Test
    void aFinalListAfterTheDeadlineIsLateAndUsesOnlyWhatWasKnown() {
        takeSnapshot(deadline.minus(Duration.ofMinutes(50)));
        jobAt(deadline.minus(Duration.ofMinutes(49))).finalList();
        List<ScoredPlayer> inTime = runs().get(0).picks();
        mongo.remove(new Query(), "scout_runs");
        mongo.insert(new PlayerMatchStat(SEASON, CHERKI, 999, 11, deadline.plus(Duration.ofHours(2)), 43, 99, true,
                90, true, 5, 5, 6, 6, 0, true, 0, 0, 0, 0, 0, 0, 0, 3, 99, 0, 0, 0, 0, 0, 0, 0, 40, null, null),
                "player_match_stats");

        assertThat(jobAt(deadline.plus(Duration.ofHours(5))).finalList().problem())
                .isEqualTo("late final list of gameweek 11");

        assertThat(runs()).singleElement().satisfies(run -> {
            assertThat(run.late()).isTrue();
            assertThat(run.picks()).isEqualTo(inTime);
        });
    }

    @Test
    void betweenADeadlineAndTheNextCopyThereIsNoEarlyList() {
        assertThat(jobAt(deadline.plusSeconds(60)).earlyList()).isEqualTo(JobResult.NOTHING_TO_DO);
        assertThat(runs()).isEmpty();
    }

    @Test
    void withoutScoringRulesTheProblemIsReportedForADay() {
        takeSnapshot(deadline.minus(Duration.ofMinutes(50)));
        mongo.remove(new Query(), "scoring_rules");

        assertThat(jobAt(deadline.minus(Duration.ofMinutes(40))).finalList().problem())
                .isEqualTo("no final list of gameweek 11");
        assertThat(jobAt(deadline.minus(Duration.ofMinutes(40))).earlyList().problem())
                .isEqualTo("no early list of gameweek 11");
        assertThat(jobAt(deadline.plus(Duration.ofHours(25))).finalList()).isEqualTo(JobResult.NOTHING_TO_DO);
    }

    @Test
    void aSuppressedPlayerLeavesTheFinalListToo() {
        takeSnapshot(deadline.minus(Duration.ofMinutes(50)));
        jobAt(deadline.minus(Duration.ofMinutes(49))).finalList();
        mongo.insert(new SuppressedPlayerDocument(SAKA));

        assertThat(jobAt(deadline.minus(Duration.ofMinutes(40))).finalList()).isEqualTo(JobResult.NOTHING_TO_DO);
        assertThat(removal.run().counts()).containsEntry("scoutListsChanged", 1)
                .containsEntry("predictionsDeleted", 4);
        assertThat(predictions()).noneMatch(row -> row.playerCode() == SAKA);

        assertThat(runs()).singleElement().satisfies(run ->
                assertThat(run.picks()).extracting(ScoredPlayer::playerCode).containsExactly(CHERKI));
        assertThat(removal.run()).isEqualTo(JobResult.NOTHING_TO_DO);
    }

    private ScoutJob jobAt(Instant now) {
        return new ScoutJob(snapshots, rawCopies, builder, views, suppressedPlayers, store,
                Clock.fixed(now, ZoneOffset.UTC));
    }

    private void takeSnapshot(Instant at) {
        RawCopies.Newest copies = rawCopies.newest().orElseThrow();
        snapshots.save(builder.build(copies.season(), 11, at, copies.bootstrap(), copies.fixtures()));
    }

    private void storeCopies(Instant fetchedAt) {
        rawResponses.insert(RawResponseDocument.of("bootstrap-static", SEASON, 10, fetchedAt,
                json.writeValueAsBytes(bootstrap)));
        rawResponses.insert(RawResponseDocument.of("fixtures", SEASON, 10, fetchedAt, savedResponse("fixtures.json")));
    }

    private JsonNode event(int number) {
        return bootstrap.get("events").get(number - 1);
    }

    private List<Prediction> predictions() {
        return mongo.findAll(Prediction.class, "predictions");
    }

    private List<ScoutRun> runs() {
        return mongo.findAll(ScoutRun.class, "scout_runs");
    }

    private PlayerMatchStat played(int code, int team, int match, double xG) {
        return new PlayerMatchStat(SEASON, code, match * 100 + team, match, deadline.minus(Duration.ofDays(60 - match)),
                team, 99, true, 90, true, 0, 0, xG, 0.1, 1, false, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 2,
                null, null);
    }
}
