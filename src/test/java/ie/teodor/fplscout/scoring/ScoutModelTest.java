package ie.teodor.fplscout.scoring;

import static ie.teodor.fplscout.scoring.Football.NOW;
import static ie.teodor.fplscout.scoring.Football.PARAMETERS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

import ie.teodor.fplscout.domain.PlayerSnapshot;
import ie.teodor.fplscout.domain.Position;
import ie.teodor.fplscout.domain.SnapshotSource;

class ScoutModelTest {

    private static final Path GOLDEN = Path.of("src/test/resources/golden/scout-ranking.txt");

    private final ScoutModel model = new ScoutModel(PARAMETERS);
    private final Football season = Football.season();

    /**
     * The whole model on a fixed made-up season. If a change to a formula is intended, delete the file and
     * run the test twice: it is written again, and the difference belongs in the same commit.
     */
    @Test
    void theRankingOfAFixedSeasonStaysTheSame() throws IOException {
        String actual = model.rank(season.view()).stream()
                .map(player -> String.format(Locale.ROOT, "%d %s score %.3f points %.2f %s %s", player.playerCode(),
                        player.position(), player.score(), player.projectedPoints(), player.reason().drivers(),
                        player.reason().summary()))
                .collect(Collectors.joining("\n", "", "\n"));
        if (Files.notExists(GOLDEN)) {
            Files.writeString(GOLDEN, actual);
            throw new AssertionError("The golden file was missing and has been written. Check it and run again");
        }

        assertThat(actual).isEqualTo(Files.readString(GOLDEN).replace("\r\n", "\n"));
    }

    @Test
    void theBestComesFirstAndTheOrderOfTheDataDoesNotMatter() {
        List<ScoredPlayer> ranked = model.rank(season.view());
        Collections.reverse(season.snapshots);

        assertThat(ranked).hasSize(56)
                .isSortedAccordingTo(Comparator.comparingDouble(ScoredPlayer::score).reversed());
        assertThat(model.rank(season.view())).extracting(ScoredPlayer::playerCode)
                .isEqualTo(ranked.stream().map(ScoredPlayer::playerCode).toList());
    }

    @Test
    void theScoreIsSeventyTwentyFiveFive() {
        GameweekView view = season.view();
        List<PlayerProjection> players = new PointsModel(PARAMETERS).project(view, 4);
        Signals signals = new Signals(PARAMETERS, view.rules(), players);
        double expected = 0;
        for (Signal signal : signals.all()) {
            double weight = switch (signal.name()) {
                case "projectedPoints" -> 0.70;
                case "value" -> 0.25;
                case "momentum" -> 0.05;
                default -> 0;
            };
            expected += weight * new Normaliser().normalise(signal, players, signals::isLikelyStarter).get(105);
        }

        assertThat(player(105).score()).isCloseTo(expected, within(1e-9));
    }

    @Test
    void aPlayerWithoutPricePeersIsRankedWithAnAverageValue() {
        change(110, 159, "a", null, 0, null);

        ScoredPlayer star = player(110);

        assertThat(star.components()).doesNotContainKey("value").containsKey("attackPer90");
        assertThat(star.reason().drivers()).doesNotContain(Driver.GOOD_VALUE);
    }

    @Test
    void aPlayerWithTooLittleDataIsNotInTheList() {
        season.player(900, 1, Position.MID, 55);

        assertThat(model.rank(season.view())).extracting(ScoredPlayer::playerCode).doesNotContain(900);
    }

    @Test
    void theStrongestComponentIsTheFirstReason() {
        for (ScoredPlayer player : model.rank(season.view())) {
            List<Driver> drivers = player.reason().drivers();
            assertThat(drivers).hasSizeLessThanOrEqualTo(4).doesNotHaveDuplicates();
            if (drivers.contains(Driver.UNDERLYING_ATTACK) && drivers.contains(Driver.MINUTES_SECURE)) {
                boolean attackFirst = drivers.indexOf(Driver.UNDERLYING_ATTACK) < drivers.indexOf(Driver.MINUTES_SECURE);
                double attack = player.components().get("attackPer90").percentile();
                double minutes = player.components().get("minutesSecurity").percentile();
                assertThat(attackFirst).isEqualTo(attack >= minutes);
            }
            assertThat(player.reason().summary()).endsWith(".").doesNotContain("null", "NaN");
        }
    }

    @Test
    void componentsThatDoNotFitThePositionAreLeftOut() {
        assertThat(player(100).components()).containsKey("cleanSheetProbability").doesNotContainKey("attackPer90");
        assertThat(player(109).components()).containsKey("attackPer90").doesNotContainKey("cleanSheetProbability");
    }

    @Test
    void theFirstPenaltyTakerIsNamed() {
        change(105, 60, "a", null, 0, 1);

        assertThat(player(105).reason().drivers()).endsWith(Driver.PENALTY_TAKER);
        assertThat(player(105).reason().summary()).endsWith("s first choice for penalties.");
    }

    @Test
    void doubtsAndPriceChangesAreWarnings() {
        change(105, 60, "a", null, 0, null);
        change(106, 60, "d", 75, 1, null);
        change(107, 60, "i", 0, -1, null);
        change(108, 60, "s", 0, 0, null);
        change(110, 60, "u", 0, 0, null);
        change(109, 60, "a", 100, 0, null);

        assertThat(warnings(105)).isEmpty();
        assertThat(warnings(109)).isEmpty();
        assertThat(warnings(106)).containsExactly(Warning.DOUBTFUL, Warning.PRICE_ROSE);
        assertThat(warnings(107)).containsExactly(Warning.INJURED, Warning.PRICE_FELL);
        assertThat(warnings(108)).containsExactly(Warning.SUSPENDED);
        assertThat(warnings(110)).containsExactly(Warning.UNAVAILABLE);
    }

    @Test
    void aBlankGameweekIsAWarningAndTheLaterMatchesStillCount() {
        season.planned.removeIf(match -> match.gameweek() == NOW && match.homeTeamCode() == 1);

        ScoredPlayer player = player(105);

        assertThat(player.reason().warnings()).containsExactly(Warning.NO_MATCH_THIS_GAMEWEEK);
        assertThat(player.upcoming()).hasSize(3);
        assertThat(player.projectedPoints()).isPositive();
    }

    private ScoredPlayer player(int code) {
        return model.rank(season.view()).stream().filter(player -> player.playerCode() == code).findFirst()
                .orElseThrow();
    }

    private List<Warning> warnings(int code) {
        return player(code).reason().warnings();
    }

    private void change(int code, int price, String status, Integer chance, int priceChange, Integer penalties) {
        season.snapshots.replaceAll(old -> old.playerCode() != code ? old
                : new PlayerSnapshot(old.season(), old.gameweek(), old.deadline(), old.capturedAt(),
                        SnapshotSource.DEADLINE, code, old.teamCode(), old.position(), price, old.ownershipPct(),
                        status, null, chance, 300, 100, priceChange, penalties, null, null, null, 1));
    }
}
