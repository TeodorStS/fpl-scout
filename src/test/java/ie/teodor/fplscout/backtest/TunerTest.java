package ie.teodor.fplscout.backtest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import ie.teodor.fplscout.domain.Position;
import ie.teodor.fplscout.scoring.BonusWeights;
import ie.teodor.fplscout.scoring.ModelParameters;
import tools.jackson.databind.json.JsonMapper;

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

    /**
     * The parameter guard. A result only counts if its season had no part in the settings, and it must be of
     * the model that the app runs.
     */
    @Test
    void noStoredResultIsFromASeasonThatTunedTheModel() throws IOException {
        List<Path> results;
        try (Stream<Path> files = Files.list(Path.of("src/main/resources/backtest"))) {
            results = files.toList();
        }
        assertThat(results).isNotEmpty();
        for (Path file : results) {
            BacktestSummary summary = JsonMapper.builder().build().readValue(Files.readString(file),
                    BacktestSummary.class);
            assertThat(file).hasFileName(summary.testSeason() + ".json");
            assertThat(ModelParameters.DEFAULT.tunedOn()).isNotEmpty().doesNotContain(summary.testSeason());
            assertThat(summary.tunedOn()).isEqualTo(ModelParameters.DEFAULT.tunedOn());
            assertThat(summary.modelVersion()).isEqualTo(ModelParameters.DEFAULT.version());
        }
    }
}
