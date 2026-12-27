package ie.teodor.fplscout.scoring;

/** Chances for things that are counted, such as goals, when only the expected number is known. */
final class Poisson {

    private Poisson() {
    }

    /** The chance of exactly {@code count}. */
    static double exactly(int count, double expected) {
        double probability = Math.exp(-expected);
        for (int i = 1; i <= count; i++) {
            probability *= expected / i;
        }
        return probability;
    }

    static double atLeast(int count, double expected) {
        double below = 0;
        for (int i = 0; i < count; i++) {
            below += exactly(i, expected);
        }
        return Math.max(0, 1 - below);
    }

    /** The expected number of complete pairs. FPL takes a point for every two goals, so a single one is free. */
    static double expectedPairs(double expected) {
        double pairs = 0;
        // Far enough: beyond this the chances are too small to matter for any football score.
        for (int count = 2; count <= 30; count++) {
            pairs += (count / 2) * exactly(count, expected);
        }
        return pairs;
    }
}
