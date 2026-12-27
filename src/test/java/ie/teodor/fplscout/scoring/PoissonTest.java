package ie.teodor.fplscout.scoring;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

class PoissonTest {

    @Test
    void givesTheKnownChancesOfNoGoals() {
        assertThat(Poisson.exactly(0, 1.0)).isCloseTo(0.368, within(0.0005));
        assertThat(Poisson.exactly(0, 0.5)).isCloseTo(0.607, within(0.0005));
    }

    @Test
    void allChancesAddUpToOne() {
        assertThat(IntStream.rangeClosed(0, 15).mapToDouble(count -> Poisson.exactly(count, 1.4)).sum())
                .isCloseTo(1, within(1e-9));
        assertThat(Poisson.atLeast(0, 3)).isEqualTo(1);
    }

    @Test
    void countsOnlyCompletePairsOfGoals() {
        // Half of the expected 2.0 goals would be 1.0, but the odd goals are free: 1.0 - P(odd) / 2,
        // with P(odd) = (1 - e^-4) / 2 = 0.4908.
        assertThat(Poisson.expectedPairs(2.0)).isCloseTo(0.7546, within(0.0001));
        assertThat(Poisson.expectedPairs(0)).isZero();
    }

    @Test
    void knowsTheChanceOfReachingACount() {
        // 1 - e^-1 - e^-1
        assertThat(Poisson.atLeast(2, 1.0)).isCloseTo(0.2642, within(0.0001));
    }
}
