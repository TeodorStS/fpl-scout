package ie.teodor.fplscout.scoring;

import static ie.teodor.fplscout.scoring.Football.NOW;
import static ie.teodor.fplscout.scoring.Football.PARAMETERS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.Random;

import org.junit.jupiter.api.Test;

import ie.teodor.fplscout.domain.PlayerMatchStat;
import ie.teodor.fplscout.domain.PlayerSnapshot;
import ie.teodor.fplscout.domain.Position;

class RateModelTest {

    private final Football football = new Football();

    /** 2024/25 has no counts of defensive actions, only zeros. */
    @Test
    void aSeasonWithoutDefensiveCountsDoesNotLowerTheRate() {
        PlayerSnapshot defender = football.player(1, 1, Position.DEF, 50);
        for (int gameweek = 10; gameweek < NOW; gameweek++) {
            football.playerMatches.add(defended(Football.SEASON, gameweek, 9));
        }
        double alone = new RateModel(PARAMETERS, football.view()).ratesOf(defender).defensiveActions();
        for (int gameweek = 1; gameweek < 10; gameweek++) {
            football.playerMatches.add(defended("2025-26", gameweek, 0));
        }

        PlayerRates rates = new RateModel(PARAMETERS, football.view()).ratesOf(defender);

        assertThat(alone).isCloseTo(9, within(1e-9));
        assertThat(rates.defensiveActions()).isCloseTo(9, within(1e-9));
        assertThat(rates.xG()).as("the other rates do use that season").isCloseTo(0.1, within(1e-9));
    }

    private static PlayerMatchStat defended(String season, int gameweek, int actions) {
        return new PlayerMatchStat(season, 1, gameweek, gameweek, Football.deadlineOf(gameweek), 1, 99, true, 90, true,
                0, 0, 0.1, 0, 0, false, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, actions, 2, null, null);
    }

    @Test
    void withoutMinutesAPlayerIsExactlyAverage() {
        PlayerSnapshot newcomer = football.player(1, 1, Position.MID, 60);
        PlayerSnapshot regular = football.player(2, 1, Position.MID, 62);
        for (int gameweek = 1; gameweek < NOW; gameweek++) {
            football.played(regular, gameweek, true, 90, 0.2, 0.1);
        }

        PlayerRates rates = new RateModel(PARAMETERS, football.view()).ratesOf(newcomer);

        assertThat(rates.xG()).isCloseTo(0.2, within(1e-9));
        assertThat(rates.xA()).isCloseTo(0.1, within(1e-9));
    }

    @Test
    void manyMinutesSpeakForThemselves() {
        PlayerSnapshot star = football.player(1, 1, Position.FWD, 60);
        // 3,000 minutes, all of them recent. The average of the position is much lower.
        for (int match = 0; match < 34; match++) {
            football.played(star, 19, true, 90, 0.6, 0);
        }
        for (int code = 2; code < 5; code++) {
            PlayerSnapshot other = football.player(code, 1, Position.FWD, 60);
            for (int match = 0; match < 34; match++) {
                football.played(other, 19, true, 90, 0.45, 0);
            }
        }

        assertThat(new RateModel(PARAMETERS, football.view()).ratesOf(star).xG()).isCloseTo(0.6, within(0.03));
    }

    @Test
    void comparesWithPlayersOfASimilarPriceWhenThereAreEnough() {
        PlayerSnapshot newcomer = football.player(1, 1, Position.MID, 100);
        for (int code = 2; code < 6; code++) {
            PlayerSnapshot other = football.player(code, 1, Position.MID, code < 4 ? 100 : 45);
            for (int gameweek = 1; gameweek < NOW; gameweek++) {
                football.played(other, gameweek, true, 90, code < 4 ? 0.5 : 0.1, 0);
            }
        }

        assertThat(new RateModel(PARAMETERS, football.view()).ratesOf(newcomer).xG()).isCloseTo(0.5, within(1e-9));
    }

    @Test
    void estimatesPulledToTheAverageAreCloserToTheTruth() {
        Random random = new Random(3);
        double[] truth = new double[200];
        double[] raw = new double[200];
        for (int code = 0; code < truth.length; code++) {
            truth[code] = 0.1 + 0.3 * random.nextDouble();
            PlayerSnapshot player = football.player(code, 1, Position.MID, 60);
            for (int gameweek = 17; gameweek < NOW; gameweek++) {
                double xG = random.nextDouble() < truth[code] ? 1 : 0;
                football.played(player, gameweek, true, 90, xG, 0);
                raw[code] += xG / 3;
            }
        }
        RateModel model = new RateModel(PARAMETERS, football.view());

        double rawError = 0;
        double error = 0;
        for (PlayerSnapshot player : football.snapshots) {
            int code = player.playerCode();
            rawError += Math.pow(raw[code] - truth[code], 2);
            error += Math.pow(model.ratesOf(player).xG() - truth[code], 2);
        }
        assertThat(error).isLessThan(rawError / 3);
    }
}
