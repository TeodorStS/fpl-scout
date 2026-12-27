package ie.teodor.fplscout.backtest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import org.junit.jupiter.api.Test;

import ie.teodor.fplscout.backtest.BacktestSummary.Interval;

class StatisticsTest {

    @Test
    void findsTheMedian() {
        assertThat(Statistics.median(List.of(9.0, 1.0, 2.0))).isEqualTo(2);
        assertThat(Statistics.median(List.of(9.0, 1.0, 2.0, 4.0))).isEqualTo(3);
    }

    @Test
    void comparesTwoOrders() {
        // Ranks 1 2 3 4 5 and 2 1 4 3 5: 1 - 6 x (1 + 1 + 1 + 1) / (5 x 24).
        assertThat(Statistics.rankCorrelation(List.of(10.0, 20.0, 30.0, 40.0, 50.0), List.of(2.0, 1.0, 4.0, 3.0, 9.0)))
                .isCloseTo(0.8, within(1e-9));
        // Ranks 1 2.5 2.5 4 and 1 2 3 4: 4.5 / sqrt(4.5 x 5).
        assertThat(Statistics.rankCorrelation(List.of(1.0, 2.0, 2.0, 3.0), List.of(1.0, 2.0, 3.0, 4.0)))
                .isCloseTo(0.9487, within(1e-4));
        assertThat(Statistics.rankCorrelation(List.of(1.0, 1.0), List.of(1.0, 2.0))).isZero();
    }

    @Test
    void theIntervalIsWiderWhenNeighboursGoTogether() {
        List<Double> values = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            values.add(i / 4 % 2 == 0 ? 1.0 : 3.0); // Runs of four equal values.
        }

        Interval alone = Statistics.interval(values, 1);
        Interval inRuns = Statistics.interval(values, 4);

        assertThat(alone.mean()).isEqualTo(2);
        // The standard error of 40 values that are 1 away from the mean is 0.158, times 1.96.
        assertThat(alone.low()).isCloseTo(2 - 0.31, within(0.05));
        assertThat(alone.high()).isCloseTo(2 + 0.31, within(0.05));
        assertThat(inRuns.high() - inRuns.low()).isGreaterThan(1.2 * (alone.high() - alone.low()));
        assertThat(Statistics.interval(Collections.nCopies(10, 2.0), 4)).isEqualTo(new Interval(2, 2, 2));
    }

    @Test
    void leastSquaresFindsTheWeightsBehindNoisyNumbers() {
        Random random = new Random(3);
        List<double[]> inputs = new ArrayList<>();
        List<Double> targets = new ArrayList<>();
        for (int i = 0; i < 5000; i++) {
            double[] input = {random.nextDouble(), random.nextInt(3), 0};
            inputs.add(input);
            targets.add(0.5 * input[0] - 2 * input[1] + random.nextGaussian() * 0.1);
        }

        double[] weights = Statistics.leastSquares(inputs, targets);

        assertThat(weights[0]).isCloseTo(0.5, within(0.02));
        assertThat(weights[1]).isCloseTo(-2, within(0.02));
        assertThat(weights[2]).as("an input that is always zero").isZero();
    }
}
