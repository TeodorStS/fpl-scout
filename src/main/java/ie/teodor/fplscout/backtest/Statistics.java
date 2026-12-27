package ie.teodor.fplscout.backtest;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/** The few calculations that the JDK doesn't have. */
final class Statistics {

    private static final int RESAMPLES = 10_000;
    /** Fixed, so that the same results always give the same interval. */
    private static final long SEED = 7;

    private Statistics() {
    }

    static double mean(List<Double> values) {
        return values.stream().mapToDouble(Double::doubleValue).average().orElse(0);
    }

    static double median(List<Double> values) {
        double[] sorted = values.stream().mapToDouble(Double::doubleValue).sorted().toArray();
        int middle = sorted.length / 2;
        return sorted.length % 2 == 1 ? sorted[middle] : (sorted[middle - 1] + sorted[middle]) / 2;
    }

    /** Spearman's rank correlation: 1 when both lists put things in the same order, 0 when they are unrelated. */
    static double rankCorrelation(List<Double> one, List<Double> other) {
        double[] x = ranks(one);
        double[] y = ranks(other);
        double mean = (x.length + 1) / 2.0;
        double both = 0;
        double squaresX = 0;
        double squaresY = 0;
        for (int i = 0; i < x.length; i++) {
            both += (x[i] - mean) * (y[i] - mean);
            squaresX += (x[i] - mean) * (x[i] - mean);
            squaresY += (y[i] - mean) * (y[i] - mean);
        }
        return squaresX == 0 || squaresY == 0 ? 0 : both / Math.sqrt(squaresX * squaresY);
    }

    /** Equal values share the average of their places. */
    private static double[] ranks(List<Double> values) {
        double[] sorted = values.stream().mapToDouble(Double::doubleValue).sorted().toArray();
        return values.stream().mapToDouble(value -> {
            int first = Arrays.binarySearch(sorted, value);
            int last = first;
            while (first > 0 && sorted[first - 1] == value) {
                first--;
            }
            while (last < sorted.length - 1 && sorted[last + 1] == value) {
                last++;
            }
            return (first + last) / 2.0 + 1;
        }).toArray();
    }

    /**
     * The range in which the true mean lies with 95% confidence (a block bootstrap): it draws gameweeks at
     * random over and over and looks at how much the mean moves. Gameweeks are drawn in runs, because
     * neighbours look ahead to the same matches and are not independent.
     *
     * @param values one per gameweek, in order
     * @param run    how many gameweeks share matches
     */
    static BacktestSummary.Interval interval(List<Double> values, int run) {
        int size = values.size();
        int length = Math.min(run, size);
        Random random = new Random(SEED);
        double[] means = new double[RESAMPLES];
        for (int sample = 0; sample < RESAMPLES; sample++) {
            double sum = 0;
            int drawn = 0;
            while (drawn < size) {
                int start = random.nextInt(size);
                for (int i = 0; i < length && drawn < size; i++, drawn++) {
                    sum += values.get((start + i) % size); // The end runs on into the start.
                }
            }
            means[sample] = sum / size;
        }
        Arrays.sort(means);
        return new BacktestSummary.Interval(mean(values), means[RESAMPLES * 25 / 1000],
                means[RESAMPLES * 975 / 1000 - 1]);
    }

    /**
     * The weights that make the weighted sum of the inputs come closest to the target (least squares).
     *
     * @param inputs one array per observation, all of the same length
     */
    static double[] leastSquares(List<double[]> inputs, List<Double> targets) {
        int size = inputs.get(0).length;
        double[][] equations = new double[size][size + 1];
        for (int n = 0; n < inputs.size(); n++) {
            double[] input = inputs.get(n);
            for (int row = 0; row < size; row++) {
                for (int column = 0; column < size; column++) {
                    equations[row][column] += input[row] * input[column];
                }
                equations[row][size] += input[row] * targets.get(n);
            }
        }
        return solve(equations);
    }

    /** Gaussian elimination. An input that is always zero gets the weight zero. */
    private static double[] solve(double[][] equations) {
        int size = equations.length;
        List<Integer> unused = new ArrayList<>();
        for (int column = 0; column < size; column++) {
            int best = column;
            for (int row = column + 1; row < size; row++) {
                if (Math.abs(equations[row][column]) > Math.abs(equations[best][column])) {
                    best = row;
                }
            }
            if (Math.abs(equations[best][column]) < 1e-9) {
                unused.add(column);
                continue;
            }
            double[] swap = equations[column];
            equations[column] = equations[best];
            equations[best] = swap;
            for (int row = 0; row < size; row++) {
                if (row != column) {
                    double factor = equations[row][column] / equations[column][column];
                    for (int i = column; i <= size; i++) {
                        equations[row][i] -= factor * equations[column][i];
                    }
                }
            }
        }
        double[] weights = new double[size];
        for (int row = 0; row < size; row++) {
            weights[row] = unused.contains(row) ? 0 : equations[row][size] / equations[row][row];
        }
        return weights;
    }
}
