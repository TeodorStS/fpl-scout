package ie.teodor.fplscout.scoring;

import static ie.teodor.fplscout.scoring.Football.NOW;
import static ie.teodor.fplscout.scoring.Football.PARAMETERS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import ie.teodor.fplscout.domain.PlayerMatchStat;
import ie.teodor.fplscout.domain.PlayerSnapshot;
import ie.teodor.fplscout.domain.Position;
import ie.teodor.fplscout.domain.SnapshotSource;

class MinutesModelTest {

    private final Football football = new Football();

    /** Someone to be compared with: starts half of the matches, for 80 minutes. */
    @BeforeEach
    void anAveragePlayer() {
        PlayerSnapshot average = football.player(1, 1, Position.MID, 50);
        for (int gameweek = 1; gameweek < NOW; gameweek++) {
            football.played(average, gameweek, gameweek % 2 == 0, gameweek % 2 == 0 ? 80 : 0, 0, 0);
        }
    }

    @Test
    void aRegularIsExpectedToStartAndToStayOn() {
        PlayerSnapshot regular = football.player(2, 1, Position.MID, 50);
        play(regular, 14, 19, true, 90);

        MinutesEstimate estimate = model().whenFit(regular);

        assertThat(estimate.starts()).isGreaterThan(0.93);
        assertThat(estimate.reaches60()).isGreaterThan(0.93);
        assertThat(estimate.minutes()).isBetween(80.0, 90.0);
    }

    @Test
    void aDoubtCountsFullyNowAndLessLater() {
        PlayerSnapshot injured = football.snapshot(NOW, 2, 1, Position.MID, 50, "i", 0);
        PlayerSnapshot doubtful = football.snapshot(NOW, 3, 1, Position.MID, 50, "d", 50);
        PlayerSnapshot gone = football.snapshot(NOW, 4, 1, Position.MID, 50, "u", 0);
        MinutesModel model = model();

        assertThat(model.availability(injured, NOW)).isZero();
        assertThat(model.availability(injured, NOW + 1)).isEqualTo(0.5);
        assertThat(model.availability(injured, NOW - 3)).as("a moved match with its old number").isZero();
        assertThat(model.availability(injured, NOW + 3)).isEqualTo(0.875);
        assertThat(model.availability(doubtful, NOW)).isEqualTo(0.5);
        assertThat(model.availability(doubtful, NOW + 1)).isEqualTo(0.75);
        assertThat(model.availability(gone, NOW + 3)).isZero();
    }

    @Test
    void anInjuryIsNotHeldAgainstThePlayer() {
        PlayerSnapshot returning = football.player(2, 1, Position.MID, 50);
        PlayerSnapshot dropped = football.player(3, 1, Position.MID, 50);
        for (PlayerSnapshot player : new PlayerSnapshot[]{returning, dropped}) {
            play(player, 8, 16, true, 90);
            play(player, 17, 19, false, 0);
        }
        for (int gameweek = 17; gameweek <= 19; gameweek++) {
            football.snapshot(gameweek, 2, 1, Position.MID, 50, "i", 0);
            football.snapshot(gameweek, 3, 1, Position.MID, 50, "a", null);
        }

        assertThat(model().whenFit(returning).starts()).isGreaterThan(0.93);
        assertThat(model().whenFit(dropped).starts()).isLessThan(0.5);
    }

    @Test
    void lastSeasonNeitherExcusesNorCounts() {
        PlayerSnapshot player = football.player(2, 1, Position.MID, 50);
        football.played(player, 19, false, 0, 0, 0);
        football.snapshots.add(new PlayerSnapshot("2025-26", 19, Football.deadlineOf(-30), Football.deadlineOf(-30),
                SnapshotSource.DEADLINE, 2, 1, Position.MID, 50, 9, "i", null, 0, 0, 0, 0, null, null, null, null, 1));
        football.playerMatches.add(new PlayerMatchStat("2025-26", 2, 5, 18, Football.deadlineOf(-30), 1, 99, true, 90,
                true, 0, 0, 0, 0, 0, false, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 2, null, null));

        assertThat(model().consideredMatches(player)).singleElement()
                .satisfies(match -> assertThat(match.season()).isEqualTo(Football.SEASON));
    }

    @Test
    void aMatchStillBeingPlayedAtTheDeadlineIsNotKnownYet() {
        PlayerSnapshot player = football.player(2, 1, Position.MID, 50);
        for (int minutesBefore : new int[]{60, 149, 150}) {
            football.playerMatches.add(new PlayerMatchStat(Football.SEASON, 2, minutesBefore, 19,
                    Football.DEADLINE.minusSeconds(60L * minutesBefore), 1, 99, true, 90, true, 0, 0, 0, 0, 0, false, 0,
                    0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 2, null, null));
        }

        assertThat(model().consideredMatches(player)).extracting(PlayerMatchStat::fixtureId).containsExactly(150);
    }

    @Test
    void aMatchPlayedDespiteADoubtCounts() {
        PlayerSnapshot player = football.player(2, 1, Position.MID, 50);
        football.snapshot(19, 2, 1, Position.MID, 50, "d", 25);
        football.played(player, 19, true, 90, 0, 0);

        assertThat(model().consideredMatches(player)).hasSize(1);
    }

    @Test
    void aSubstituteGetsFewMinutesAndNoSixtyMinuteMark() {
        PlayerSnapshot substitute = football.player(2, 1, Position.MID, 50);
        play(substitute, 10, 19, false, 20);

        MinutesEstimate estimate = model().whenFit(substitute);

        assertThat(estimate.plays()).isGreaterThan(0.75);
        assertThat(estimate.reaches60()).isLessThan(0.05);
        assertThat(estimate.minutes()).isCloseTo(20, within(5.0));
    }

    @Test
    void theNewestMatchesCountMost() {
        PlayerSnapshot rising = football.player(2, 1, Position.MID, 50);
        PlayerSnapshot falling = football.player(3, 1, Position.MID, 50);
        play(rising, 12, 15, false, 0);
        play(rising, 16, 19, true, 90);
        play(falling, 12, 15, true, 90);
        play(falling, 16, 19, false, 0);

        assertThat(model().whenFit(rising).starts()).isGreaterThan(model().whenFit(falling).starts() + 0.3);
    }

    private void play(PlayerSnapshot player, int from, int to, boolean started, int minutes) {
        for (int gameweek = from; gameweek <= to; gameweek++) {
            football.played(player, gameweek, started, minutes, 0, 0);
        }
    }

    private MinutesModel model() {
        return new MinutesModel(PARAMETERS, football.view());
    }
}
