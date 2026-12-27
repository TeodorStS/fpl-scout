package ie.teodor.fplscout.backtest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

import ie.teodor.fplscout.backtest.BacktestSummary.MethodResult;
import ie.teodor.fplscout.domain.Fixture;
import ie.teodor.fplscout.domain.PlayerMatchStat;
import ie.teodor.fplscout.domain.Position;
import ie.teodor.fplscout.scoring.GameweekView;
import ie.teodor.fplscout.scoring.ModelParameters;
import ie.teodor.fplscout.scoring.PlayerProjection;
import ie.teodor.fplscout.scoring.ScoredPlayer;
import ie.teodor.fplscout.scoring.ScoutModel;

/** Proves that the replay hides the future and that the results mean what they say. */
class BacktestTest {

    private static final ModelParameters PARAMETERS = Tuner.with(ModelParameters.DEFAULT, "tunedOn", List.of());

    private final MadeUpSeason data = new MadeUpSeason(1);

    /** The poison test: everything after the deadline becomes nonsense, and nothing may change. */
    @Test
    void nothingAfterTheDeadlineReachesTheModelOrTheSimpleMethods() {
        int gameweek = 12;
        ArchiveSeason season = data.build();
        List<ScoredPlayer> before = new ScoutModel(PARAMETERS).rank(new ArchiveGameweekView(season, null, gameweek));
        List<Map<Integer, Double>> simple = simpleScores(season, gameweek);

        for (int i = 0; i < data.matches.size(); i++) {
            PlayerMatchStat row = data.matches.get(i);
            if (row.gameweek() >= gameweek) {
                Fixture match = fixture(row.fixtureId());
                // The price and transfers of this gameweek were known, those of the later ones were not.
                data.matches.set(i, MadeUpSeason.row(match, row.playerCode(), row.teamCode(), row.opponentCode(),
                        row.wasHome(), 90, row.playerCode() % 2 == 0, 9, 99,
                        row.gameweek() == gameweek ? row.priceTenths() : 200));
                if (row.gameweek() > gameweek) {
                    data.transfers.put(new ArchiveSeason.MatchKey(row.playerCode(), row.fixtureId()),
                            new ArchiveSeason.Transfers(9_999_999, 0));
                }
            }
        }
        data.fixtures.replaceAll(match -> match.gameweek() < gameweek ? match : new Fixture(match.season(),
                match.fplId(), match.gameweek(), match.kickoff(), match.homeTeamCode(), match.awayTeamCode(), 0, 0,
                true, 50, 50));
        ArchiveSeason poisoned = data.build();

        assertThat(new ScoutModel(PARAMETERS).rank(new ArchiveGameweekView(poisoned, null, gameweek)))
                .isNotEmpty().isEqualTo(before);
        assertThat(simpleScores(poisoned, gameweek)).isEqualTo(simple);
        assertThat(new ScoutModel(PARAMETERS).rank(new ArchiveGameweekView(poisoned, null, gameweek + 1)))
                .as("the poison does reach the next gameweek").isNotEqualTo(new ScoutModel(PARAMETERS)
                        .rank(new ArchiveGameweekView(new MadeUpSeason(1).build(), null, gameweek + 1)));
    }

    /** A model that is told the real points must come out near perfect, or the measuring is wrong. */
    @Test
    void aModelThatKnowsTheResultsScoresNearPerfect() {
        ArchiveSeason season = data.build();
        PickMethod oracle = method("ORACLE", (view, player) -> realPoints(season, view, player));
        PickMethod worst = method("WORST", (view, player) -> -realPoints(season, view, player));

        List<MethodResult> results = new Metrics(PARAMETERS, new Backtest(PARAMETERS).replay(season, null))
                .compare(oracle, List.of(worst, Baseline.FORM));

        assertThat(results).filteredOn(result -> result.method().equals("ORACLE")).hasSize(5).allSatisfy(result -> {
            assertThat(result.rankCorrelation()).isCloseTo(1, within(1e-9));
            assertThat(result.value()).isPositive();
        });
        assertThat(only(results, "MID", "ORACLE").hitRate()).isGreaterThan(0.95);
        assertThat(only(results, "ALL", "WORST").rankCorrelation()).isCloseTo(-1, within(1e-9));
        assertThat(only(results, "ALL", "WORST").modelAdvantage().low()).isPositive();
        assertThat(only(results, "ALL", "FORM").rankCorrelation())
                .as("points here are random, so form knows nothing").isBetween(-0.2, 0.2);
        assertThat(only(results, "ALL", Metrics.RANDOM_STARTER).pointsPerPick())
                .isBetween(only(results, "ALL", "WORST").pointsPerPick(), only(results, "ALL", "ORACLE").pointsPerPick());
    }

    @Test
    void startsAtGameweekSixAndStopsWhenTheMatchesRunOut() {
        List<Moment> moments = new Backtest(PARAMETERS).replay(data.build(), null);

        assertThat(moments).extracting(moment -> moment.view().gameweek()).startsWith(6)
                .endsWith(MadeUpSeason.GAMEWEEKS - 3).isSorted();
        assertThat(moments.get(0).future().get(101)).hasSize(4)
                .allMatch(match -> match.kickoff().isAfter(moments.get(0).view().asOf()));
    }

    @Test
    void theDeadlineIsNinetyMinutesBeforeTheFirstMatch() {
        assertThat(data.build().deadline(1))
                .isEqualTo(MadeUpSeason.START.plus(Duration.ofDays(7)).minus(Duration.ofMinutes(90)));
    }

    @Test
    void aPlayerWhoseClubHasNoMatchStaysInTheGame() {
        // Match 72 of gameweek 7 is moved to gameweek 9, so both clubs are without one in 7.
        Fixture moved = fixture(72);
        Fixture later = new Fixture(moved.season(), 72, 9, fixture(90).kickoff().plus(Duration.ofDays(2)),
                moved.homeTeamCode(), moved.awayTeamCode(), 0, 0, true, 1, 1);
        data.fixtures.set(data.fixtures.indexOf(moved), later);
        data.matches.replaceAll(row -> row.fixtureId() != 72 ? row : MadeUpSeason.row(later, row.playerCode(),
                row.teamCode(), row.opponentCode(), row.wasHome(), 90, true, 0, 2, 45));

        ArchiveSeason season = data.build();

        assertThat(season.snapshots().get(7)).hasSize(MadeUpSeason.CLUBS * 16);
        assertThat(season.snapshots().get(7)).filteredOn(player -> player.teamCode() == moved.homeTeamCode())
                .hasSize(16).allMatch(player -> player.transfersInEvent() == 0);
        GameweekView view = new ArchiveGameweekView(season, null, 7);
        assertThat(view.upcomingMatches(moved.homeTeamCode(), 3)).extracting(match -> match.gameweek())
                .containsExactly(8, 9, 9);
    }

    @Test
    void refusesToTestOnASeasonThatTunedTheModel() {
        ArchiveSeason season = data.build();
        ModelParameters tuned = Tuner.with(PARAMETERS, "tunedOn", List.of("2025-26"));

        assertThatThrownBy(() -> new SeasonTest(tuned, season, null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theSummaryIsTheSameEveryTime() {
        BacktestSummary summary = new SeasonTest(PARAMETERS, data.build(), null).summary();

        assertThat(summary).isEqualTo(new SeasonTest(PARAMETERS, data.build(), null).summary());
        assertThat(summary.methods()).hasSize(5 * 5);
        assertThat(summary.accuracy().get(0).predictions())
                .isEqualTo(summary.starts().stream().mapToInt(BacktestSummary.Bucket::predictions).sum());
        assertThat(summary.cleanSheets().stream().mapToInt(BacktestSummary.Bucket::predictions).sum())
                .isEqualTo(12 * MadeUpSeason.CLUBS);
        assertThat(BacktestReport.of(summary)).contains("MODEL", "RANDOM_STARTER", "UNDERLYING_AHEAD");
    }

    private static List<Map<Integer, Double>> simpleScores(ArchiveSeason season, int gameweek) {
        GameweekView view = new ArchiveGameweekView(season, null, gameweek);
        List<PlayerProjection> players = new ScoutModel(PARAMETERS).project(view);
        return List.of(Baseline.FORM.scores(view, players), Baseline.POINTS_PER_GAME.scores(view, players),
                Baseline.CROWD.scores(view, players));
    }

    private Fixture fixture(int id) {
        return data.fixtures.stream().filter(match -> match.fplId() == id).findFirst().orElseThrow();
    }

    private static MethodResult only(List<MethodResult> results, String position, String method) {
        assertThat(position).isIn("ALL", Position.MID.name());
        return results.stream().filter(result -> result.position().equals(position) && result.method().equals(method))
                .findFirst().orElseThrow();
    }

    private static double realPoints(ArchiveSeason season, GameweekView view, PlayerProjection player) {
        return season.playerMatches().stream().filter(match -> match.playerCode() == player.player().playerCode()
                        && match.kickoff().isAfter(view.asOf())).limit(4)
                .mapToInt(PlayerMatchStat::totalPoints).sum();
    }

    private interface Score {
        double of(GameweekView view, PlayerProjection player);
    }

    private static PickMethod method(String name, Score score) {
        return new PickMethod() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public Map<Integer, Double> scores(GameweekView view, List<PlayerProjection> players) {
                return players.stream().collect(Collectors.toMap(player -> player.player().playerCode(),
                        player -> score.of(view, player)));
            }
        };
    }
}
