package ie.teodor.fplscout.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;

import ie.teodor.fplscout.TestcontainersConfiguration;
import ie.teodor.fplscout.domain.FixtureSnapshot;
import ie.teodor.fplscout.domain.FixtureSnapshot.PlannedMatch;
import ie.teodor.fplscout.domain.PlayerMatchStat;
import ie.teodor.fplscout.domain.PlayerSnapshot;
import ie.teodor.fplscout.domain.Position;
import ie.teodor.fplscout.domain.ScoringRules;
import ie.teodor.fplscout.domain.SnapshotSource;
import ie.teodor.fplscout.domain.TeamMatchStat;
import ie.teodor.fplscout.scoring.GameweekView;

/** What the model gets to see, read from a real MongoDB in Docker. */
@Tag("integration")
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class MongoGameweekViewsIntegrationTest {

    private static final String SEASON = "2026-27";
    private static final Instant DEADLINE = Instant.parse("2026-12-29T18:00:00Z");
    private static final ScoringRules RULES = new ScoringRules(2, 1, Map.of(Position.MID, 5), 3,
            Map.of(Position.MID, 1), Map.of(Position.MID, 0), 1, -1, Map.of(Position.MID, 2),
            Map.of(Position.MID, 12));

    @Autowired
    MongoTemplate mongo;
    @Autowired
    MongoGameweekViews views;
    @Autowired
    ReferenceStore references;

    @BeforeEach
    void startWithThreeGameweeks() {
        Stream.of(SnapshotStore.PLAYERS, SnapshotStore.FIXTURES, MatchStatStore.PLAYER_STATS,
                MatchStatStore.TEAM_STATS, "scoring_rules").forEach(name -> mongo.remove(new Query(), name));
        references.saveScoringRules(SEASON, RULES);
        for (int gameweek = 17; gameweek <= 19; gameweek++) {
            Instant deadline = DEADLINE.plus(Duration.ofDays(7L * (gameweek - 18)));
            Instant kickoff = deadline.plus(Duration.ofHours(2));
            mongo.insert(new PlayerSnapshot(SEASON, gameweek, deadline, deadline, SnapshotSource.DEADLINE, 7, 3,
                    Position.MID, 60 + gameweek, 5, "a", null, null, 0, 0, 0, null, null, null, null, 1),
                    SnapshotStore.PLAYERS);
            mongo.insert(new FixtureSnapshot(SEASON, gameweek, deadline, deadline, SnapshotSource.DEADLINE,
                    List.of(new PlannedMatch(gameweek, gameweek, kickoff, 3, 4))), SnapshotStore.FIXTURES);
            mongo.insert(new PlayerMatchStat(SEASON, 7, gameweek, gameweek, kickoff, 3, 4, true, 90, true, 1, 0, 0.4,
                    0.1, 1, false, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 5, null, null),
                    MatchStatStore.PLAYER_STATS);
            mongo.insert(new TeamMatchStat(SEASON, 3, gameweek, gameweek, kickoff, 4, true, 1, 1, 1.2, 0.9, true),
                    MatchStatStore.TEAM_STATS);
        }
    }

    @Test
    void showsOnlyWhatWasKnownAtTheDeadline() {
        GameweekView view = views.load(SEASON, 18).orElseThrow();

        assertThat(view.asOf()).isEqualTo(DEADLINE);
        assertThat(view.rules()).isEqualTo(RULES);
        assertThat(view.players()).extracting(PlayerSnapshot::priceTenths).containsExactly(78);
        assertThat(view.earlierSnapshotsOf(7)).extracting(PlayerSnapshot::gameweek).containsExactly(17);
        assertThat(view.matchesOf(7)).extracting(PlayerMatchStat::gameweek).containsExactly(17);
        assertThat(view.teamMatches()).extracting(TeamMatchStat::gameweek).containsExactly(17);
        assertThat(view.upcomingMatches(4, 4)).singleElement().satisfies(match -> {
            assertThat(match.opponentCode()).isEqualTo(3);
            assertThat(match.home()).isFalse();
        });
    }

    @Test
    void lastSeasonsMatchesAreThereButNotOlderOnes() {
        for (String season : List.of("2024-25", "2025-26")) {
            mongo.insert(new TeamMatchStat(season, 3, 1, 38, DEADLINE.minus(Duration.ofDays(230)), 4, true, 1, 1, 1.2,
                    0.9, true), MatchStatStore.TEAM_STATS);
        }

        assertThat(views.load(SEASON, 18).orElseThrow().teamMatches()).extracting(TeamMatchStat::season)
                .containsExactlyInAnyOrder("2025-26", SEASON);
    }

    @Test
    void thereIsNoViewWithoutACompleteSnapshot() {
        assertThat(views.load(SEASON, 16)).isEmpty();

        mongo.remove(new Query(), SnapshotStore.FIXTURES);
        mongo.insert(new FixtureSnapshot(SEASON, 18, DEADLINE, DEADLINE, SnapshotSource.DAILY, List.of()),
                SnapshotStore.FIXTURES);
        assertThat(views.load(SEASON, 18)).as("an empty fixture list is missing data").isEmpty();
    }

    @Test
    void thereIsNoViewWithoutScoringRules() {
        mongo.remove(new Query(), ScoringRulesDocument.class);

        assertThat(views.load(SEASON, 18)).isEmpty();
    }
}
