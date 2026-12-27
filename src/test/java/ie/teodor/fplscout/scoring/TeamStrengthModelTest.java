package ie.teodor.fplscout.scoring;

import static ie.teodor.fplscout.scoring.Football.DEADLINE;
import static ie.teodor.fplscout.scoring.Football.PARAMETERS;
import static ie.teodor.fplscout.scoring.Football.SEASON;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

import org.junit.jupiter.api.Test;

import ie.teodor.fplscout.backtest.Tuner;
import ie.teodor.fplscout.domain.TeamMatchStat;

class TeamStrengthModelTest {

    private final TeamStrengthModel model = new TeamStrengthModel(PARAMETERS);

    @Test
    void findsTheStrengthsThatTheScoresWereMadeFrom() {
        int clubs = 20;
        double[] attack = new double[clubs];
        double[] defence = new double[clubs];
        for (int club = 0; club < clubs; club++) {
            attack[club] = 0.6 + 0.8 * club / (clubs - 1);
            defence[club] = 0.6 + 0.8 * (club * 7 % clubs) / (clubs - 1);
        }
        Random random = new Random(7);
        List<TeamMatchStat> matches = new ArrayList<>();
        for (int season = 0; season < 10; season++) {
            for (int home = 0; home < clubs; home++) {
                for (int away = 0; away < clubs; away++) {
                    if (home != away) {
                        add(matches, DEADLINE.minus(Duration.ofDays(1)), home, away,
                                draw(random, 1.4 * attack[home] * defence[away] * 1.2),
                                draw(random, 1.4 * attack[away] * defence[home]));
                    }
                }
            }
        }

        TeamRatings ratings = model.fit(matches, SEASON, DEADLINE);

        // Even ten seasons of scores hold some luck, so single clubs may be further off than all of them together.
        double error = 0;
        for (int club = 0; club < clubs; club++) {
            error += Math.abs(ratings.attack().get(club) - attack[club]) / (2 * clubs);
            error += Math.abs(ratings.defence().get(club) - defence[club]) / (2 * clubs);
            assertThat(ratings.attack().get(club)).as("attack of %d", club).isCloseTo(attack[club], within(0.16));
            assertThat(ratings.defence().get(club)).as("defence of %d", club).isCloseTo(defence[club], within(0.16));
        }
        assertThat(error).isLessThan(0.05);
        assertThat(ratings.homeFactor()).isCloseTo(1.2, within(0.05));
        assertThat(ratings.averageGoals()).isCloseTo(1.4, within(0.05));
    }

    @Test
    void equalClubsAreAllAverage() {
        List<TeamMatchStat> matches = new ArrayList<>();
        for (int round = 0; round < 100; round++) {
            for (int home = 1; home <= 4; home++) {
                for (int away = 1; away <= 4; away++) {
                    if (home != away) {
                        add(matches, DEADLINE.minus(Duration.ofDays(1)), home, away, 3, 2);
                    }
                }
            }
        }

        TeamRatings ratings = model.fit(matches, SEASON, DEADLINE);

        assertThat(ratings.attack().values()).allSatisfy(rating -> assertThat(rating).isCloseTo(1, within(1e-6)));
        assertThat(ratings.defence().values()).allSatisfy(rating -> assertThat(rating).isCloseTo(1, within(1e-6)));
        assertThat(ratings.homeFactor()).isCloseTo(1.5, within(0.02));
    }

    @Test
    void aShortHalfLifeNoticesAnImprovingClubSooner() {
        List<TeamMatchStat> matches = new ArrayList<>();
        for (int week = 1; week <= 30; week++) {
            Instant kickoff = DEADLINE.minus(Duration.ofDays(7L * week));
            add(matches, kickoff, 1, 2, week <= 15 ? 3 : 1, 1);
            add(matches, kickoff, 3, 4, 1, 1);
        }

        assertThat(withHalfLife(30).fit(matches, SEASON, DEADLINE).attack().get(1))
                .isGreaterThan(withHalfLife(365).fit(matches, SEASON, DEADLINE).attack().get(1) + 0.1);
    }

    @Test
    void theUsualOpponentPlaysAsOftenAtHomeAsAway() {
        TeamRatings ratings = new TeamRatings(1.4, 1.2, Map.of(), Map.of(1, 0.8));

        // 1.4 x 0.8 = 1.12 when the club is at home and 1.344 when it is away.
        assertThat(ratings.usualOpponentGoals(1)).isCloseTo(1.232, within(1e-9));
    }

    @Test
    void aMatchIsEasierAgainstAWeakClubAndHarderAwayToAStrongOne() {
        TeamRatings ratings = new TeamRatings(1.4, 1.2, Map.of(1, 0.7, 2, 1.4), Map.of(1, 1.3, 2, 0.7));

        assertThat(ratings.difficulty(1, true, 0.4)).isEqualTo(Difficulty.EASIER);
        assertThat(ratings.difficulty(3, true, 0.4)).isEqualTo(Difficulty.AVERAGE);
        assertThat(ratings.difficulty(3, false, 0.4)).isEqualTo(Difficulty.AVERAGE);
        assertThat(ratings.difficulty(2, false, 0.4)).isEqualTo(Difficulty.HARDER);
    }

    @Test
    void withoutMatchesEveryClubIsAverage() {
        TeamRatings ratings = model.fit(List.of(), SEASON, DEADLINE);

        assertThat(ratings.expectedGoals(1, 2, false)).isEqualTo(1.4);
        assertThat(ratings.expectedGoals(1, 2, true)).isCloseTo(1.61, within(1e-9));
    }

    @Test
    void oneBigWinDoesNotMakeAGiant() {
        List<TeamMatchStat> matches = new ArrayList<>();
        add(matches, DEADLINE.minus(Duration.ofDays(3)), 1, 2, 7, 0);

        assertThat(model.fit(matches, SEASON, DEADLINE).attack().get(1)).isBetween(1.1, 2.0);
    }

    @Test
    void ignoresTheXgOfAMatchWithMissingPlayers() {
        TeamMatchStat complete = row(DEADLINE.minus(Duration.ofDays(3)), 1, 2, true, 2, 2, 2.0, true);
        TeamMatchStat incomplete = row(DEADLINE.minus(Duration.ofDays(3)), 1, 2, true, 2, 2, 0.1, false);

        assertThat(model.fit(List.of(incomplete), SEASON, DEADLINE)).isEqualTo(model.fit(List.of(complete), SEASON, DEADLINE));
    }

    @Test
    void lastSeasonCountsAsMuchAsTheSettingSays() {
        List<TeamMatchStat> matches = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            matches.add(new TeamMatchStat("2025-26", 1, i, 1, DEADLINE, 2, true, 3, 0, 3, 0, true));
            matches.add(new TeamMatchStat("2025-26", 2, i, 1, DEADLINE, 1, false, 0, 3, 0, 3, true));
        }

        TeamRatings ratings = model.fit(matches, SEASON, DEADLINE);
        TeamRatings without = new TeamStrengthModel(Tuner.with(PARAMETERS, "lastSeasonWeight", 0.0))
                .fit(matches, SEASON, DEADLINE);

        assertThat(ratings.attack().get(1)).isGreaterThan(1.2);
        assertThat(without.attack().get(1)).isCloseTo(1, within(1e-9));
    }

    /** Without the average matches that are added to every club, because they weigh more when old matches fade. */
    private static TeamStrengthModel withHalfLife(double days) {
        return new TeamStrengthModel(Tuner.with(Tuner.with(PARAMETERS, "teamPriorMatches", 0.0), "halfLifeDays", days));
    }

    private static void add(List<TeamMatchStat> matches, Instant kickoff, int home, int away, int homeGoals,
            int awayGoals) {
        matches.add(row(kickoff, home, away, true, homeGoals, awayGoals, homeGoals, true));
        matches.add(row(kickoff, away, home, false, awayGoals, homeGoals, awayGoals, true));
    }

    private static TeamMatchStat row(Instant kickoff, int team, int opponent, boolean home, int goalsFor,
            int goalsAgainst, double xG, boolean complete) {
        return new TeamMatchStat(Football.SEASON, team, 1, 1, kickoff, opponent, home, goalsFor, goalsAgainst, xG,
                goalsAgainst, complete);
    }

    private static int draw(Random random, double expected) {
        double limit = Math.exp(-expected);
        double product = random.nextDouble();
        int count = 0;
        while (product > limit) {
            product *= random.nextDouble();
            count++;
        }
        return count;
    }
}
