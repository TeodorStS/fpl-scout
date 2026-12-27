package ie.teodor.fplscout.backtest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.Test;

import ie.teodor.fplscout.domain.Position;
import ie.teodor.fplscout.scoring.BonusWeights;
import ie.teodor.fplscout.scoring.ModelParameters;

class TunerTest {

    @Test
    void changesOneSettingAndKeepsTheRest() {
        ModelParameters changed = Tuner.with(ModelParameters.DEFAULT, "startMatches", 99);

        assertThat(changed.startMatches()).isEqualTo(99);
        assertThat(Tuner.with(changed, "startMatches", ModelParameters.DEFAULT.startMatches()))
                .isEqualTo(ModelParameters.DEFAULT);
        assertThatThrownBy(() -> Tuner.with(changed, "startMatch", 1)).hasMessageContaining("startMatch");
    }

    /** In the made-up season bonus is a quarter of random points, so only the time on the pitch can explain it. */
    @Test
    void bonusWeightsComeFromTheMatches() {
        BonusWeights weights = Tuner.bonusWeights(List.of(new MadeUpSeason(1).build())).get(Position.MID);

        assertThat(weights.per90()).isBetween(0.8, 1.6);
        assertThat(weights.goal()).as("nobody scores there").isZero();
        assertThat(weights.cleanSheet()).isZero();
    }
}
