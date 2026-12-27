package ie.teodor.fplscout.scoring;

import static ie.teodor.fplscout.scoring.Football.NOW;
import static ie.teodor.fplscout.scoring.Football.PARAMETERS;
import static ie.teodor.fplscout.scoring.Football.RULES;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

import ie.teodor.fplscout.domain.FixtureSnapshot.PlannedMatch;
import ie.teodor.fplscout.backtest.Tuner;
import ie.teodor.fplscout.domain.PlayerSnapshot;
import ie.teodor.fplscout.domain.Position;

class PointsModelTest {

    private static final PlayerRates RATES = new PlayerRates(0.3, 0.2, 0, 0.2, 8, 0.5);
    private static final MinutesEstimate MINUTES = new MinutesEstimate(0.85, 0.9, 0.8, 72);

    private final PointsModel model = new PointsModel(PARAMETERS);
    private final Football season = Football.season();

    @Test
    void addsUpAMidfielderAsByHand() {
        // Playing 0.9 + 0.8, goals 5 x 0.3, assists 3 x 0.2, clean sheet 1 x 0.8 x 0.3679,
        // 12 actions with 7.111 expected: 2 x 0.9 x 0.0585, cards 0.2 x 0.8.
        // 1.7 + 1.5 + 0.6 + 0.2943 + 0.1054 - 0.16
        assertThat(points(Position.MID, 0.3, 0.2, 1.0)).isCloseTo(4.04, within(0.01));
    }

    @Test
    void addsUpADefenderAsByHand() {
        // Playing 1.7, goals 6 x 0.05, assists 3 x 0.1, clean sheet 4 x 0.8 x 0.2466,
        // conceding 0.9 x 0.3930 pairs from 1.2444 goals, 10 actions: 2 x 0.9 x 0.1809,
        // cards 0.16.
        // 1.7 + 0.3 + 0.3 + 0.7891 - 0.3537 + 0.3257 - 0.16
        assertThat(points(Position.DEF, 0.05, 0.1, 1.4)).isCloseTo(2.90, within(0.01));
    }

    @Test
    void paysAKeeperForSavesAndMoreOfThemUnderPressure() {
        PlayerRates keeper = new PlayerRates(0, 0, 3, 0, 0, 0);
        MinutesEstimate always = new MinutesEstimate(1, 1, 1, 90);

        double usual = PointsModel.points(RULES, Position.GKP, always, keeper, 0, 0, 1, 1);
        double busy = PointsModel.points(RULES, Position.GKP, always, keeper, 0, 0, 1, 1.5);

        assertThat(busy - usual).isCloseTo(0.5, within(1e-9));
    }

    @Test
    void aForwardGetsNothingForACleanSheet() {
        assertThat(points(Position.FWD, 0.3, 0.2, 0.1)).isEqualTo(points(Position.FWD, 0.3, 0.2, 3.0));
    }

    @Test
    void anOlderSeasonsRulesDifferOnlyByTheDefensivePoints() {
        double now = PointsModel.points(RULES, Position.DEF, MINUTES, RATES, 0, 0, 1, 1);
        double before = PointsModel.points(Football.rules(0), Position.DEF, MINUTES, RATES, 0, 0, 1, 1);

        assertThat(now - before).isCloseTo(2 * 0.9 * Poisson.atLeast(10, 8 * 72 / 0.9 / 90), within(1e-9));
    }

    @Test
    void thePlayersGoalsAddUpToTheClubs() {
        List<PlayerProjection> projections = model.project(season.view(), 4);

        Map<Integer, List<PlayerProjection>> clubs =
                projections.stream().collect(Collectors.groupingBy(player -> player.player().teamCode()));
        assertThat(clubs).hasSize(4);
        clubs.values().forEach(club -> {
            for (int match = 0; match < 4; match++) {
                int index = match;
                double expected = club.get(0).matches().get(index).teamGoals();
                double goals = club.stream().mapToDouble(player -> player.matches().get(index).goals()).sum();
                double assists = club.stream().mapToDouble(player -> player.matches().get(index).assists()).sum();
                assertThat(goals).isCloseTo(expected * 0.97, within(1e-9));
                assertThat(assists).isPositive().isLessThanOrEqualTo(goals);
            }
        });
    }

    @Test
    void everyChanceIsAChance() {
        assertThat(model.project(season.view(), 4)).hasSize(56).allSatisfy(player -> {
            assertThat(player.matches()).hasSize(4);
            assertThat(player.matches()).allSatisfy(match -> {
                MinutesEstimate minutes = match.minutes();
                assertThat(match.cleanSheet()).isBetween(0.0, 1.0);
                assertThat(minutes.starts()).isBetween(0.0, minutes.plays());
                assertThat(minutes.reaches60()).isBetween(0.0, minutes.starts());
                assertThat(minutes.plays()).isLessThanOrEqualTo(1);
                assertThat(minutes.minutes()).isBetween(0.0, 90.0);
                assertThat(match.points()).isFinite();
            });
        });
    }

    @Test
    void bonusComesFromTheWeightsOrElseFromThePlayersOwnRate() {
        ModelParameters own = Tuner.with(PARAMETERS, "bonusWeights", Map.of());
        ModelParameters weighted = Tuner.with(PARAMETERS, "bonusWeights",
                Map.of(Position.FWD, new BonusWeights(0.1, 1.5, 0.7, 0.2)));

        MatchProjection forward = firstMatch(weighted, 109);
        MinutesEstimate time = forward.minutes();
        assertThat(forward.bonusPoints()).isCloseTo(0.1 * time.minutes() / 90 + 1.5 * forward.goals()
                + 0.7 * forward.assists() + 0.2 * time.reaches60() * forward.cleanSheet(), within(1e-9));
        assertThat(firstMatch(weighted, 105)).as("a midfielder has no weights here").isEqualTo(firstMatch(own, 105));
    }

    @Test
    void aCorrectionMovesThePointsAndLeavesOthersAlone() {
        ModelParameters none = Tuner.with(PARAMETERS, "corrections", Map.of());
        ModelParameters corrected = Tuner.with(PARAMETERS, "corrections",
                Map.of(Position.FWD, new Correction(0.5, 0.8)));

        MatchProjection before = firstMatch(none, 109);
        assertThat(firstMatch(corrected, 109).points())
                .isCloseTo(0.5 * before.minutes().plays() + 0.8 * before.points(), within(1e-9));
        assertThat(firstMatch(corrected, 105)).isEqualTo(firstMatch(none, 105));
    }

    private MatchProjection firstMatch(ModelParameters parameters, int code) {
        return new PointsModel(parameters).project(season.view(), 1).stream()
                .filter(player -> player.player().playerCode() == code).findFirst().orElseThrow().matches().get(0);
    }

    @Test
    void aStrongerOpponentNeverHelps() {
        TeamRatings weak = new TeamRatings(1.4, 1.15, Map.of(2, 0.8), Map.of(2, 1.2));
        TeamRatings strong = new TeamRatings(1.4, 1.15, Map.of(2, 1.5), Map.of(2, 0.7));

        assertThat(strong.expectedGoals(1, 2, true)).isLessThan(weak.expectedGoals(1, 2, true));
        assertThat(Poisson.exactly(0, strong.expectedGoals(2, 1, false)))
                .isLessThan(Poisson.exactly(0, weak.expectedGoals(2, 1, false)));
    }

    @Test
    void aDoubleGameweekIsTheSumOfItsMatches() {
        season.plan(205, NOW, 1, 3);

        PlayerProjection player = projection(105);

        List<MatchProjection> matches = player.matches();
        assertThat(matches.stream().filter(match -> match.match().gameweek() == NOW)).hasSize(2);
        assertThat(player.points()).isEqualTo(matches.stream().mapToDouble(MatchProjection::points).sum());
        PlayerProjection single = model.project(season.view(), 1).stream()
                .filter(other -> other.player().playerCode() == 105).findFirst().orElseThrow();
        assertThat(single.points()).isEqualTo(matches.get(0).points());
    }

    @Test
    void anInjuredPlayersGoalsGoToTheOthers() {
        double before = projection(110).matches().get(0).goals();
        season.snapshots.removeIf(player -> player.playerCode() == 109);
        season.snapshot(NOW, 109, 1, Position.FWD, 60, "i", 0);

        assertThat(projection(109).matches().get(0).points()).isZero();
        assertThat(projection(109).matches().get(1).points()).isPositive();
        assertThat(projection(110).matches().get(0).goals()).isGreaterThan(before);
    }

    @Test
    void nothingAfterTheDeadlineChangesTheResult() {
        List<PlayerProjection> before = model.project(season.view(), 4);

        PlayerSnapshot player = season.snapshots.get(0);
        for (int gameweek = NOW; gameweek < NOW + 10; gameweek++) {
            season.snapshot(gameweek + 1, player.playerCode(), 3, Position.FWD, 200, "i", 0);
            season.played(player, gameweek, true, 90, 50, 50);
            season.result(gameweek, 1, 2, 40, 40);
        }

        assertThat(model.project(season.view(), 4)).isEqualTo(before);
    }

    @Test
    void theSameDataGivesTheSameResultInAnyOrder() {
        List<PlayerProjection> before = model.project(season.view(), 4);

        Collections.reverse(season.planned);

        assertThat(model.project(season.view(), 4)).isEqualTo(before);
    }

    @Test
    void aPostponedMatchIsLeftOut() {
        season.planned.add(new PlannedMatch(999, null, null, 1, 4));

        assertThat(projection(105).matches()).extracting(match -> match.match().fixtureId()).doesNotContain(999);
    }

    private PlayerProjection projection(int code) {
        return model.project(season.view(), 4).stream()
                .filter(player -> player.player().playerCode() == code).findFirst().orElseThrow();
    }

    private static double points(Position position, double goals, double assists, double opponentGoals) {
        return PointsModel.points(RULES, position, MINUTES, RATES, goals, assists, opponentGoals, 1);
    }
}
