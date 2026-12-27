package ie.teodor.fplscout.scoring;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.function.Predicate;
import java.util.function.ToDoubleBiFunction;

import ie.teodor.fplscout.domain.Position;

/**
 * Makes signals comparable. The result says how far a player is from the average of the likely starters in
 * the same position, counted in typical differences (a z-score). Defenders are never compared with forwards.
 */
public class Normaliser {

    /** One extraordinary week must not outweigh everything else. */
    private static final double LIMIT = 3;

    /** By player code. Players whose signal is empty are left out, and so are positions without a comparison group. */
    public Map<Integer, Double> normalise(Signal signal, List<PlayerProjection> players,
            Predicate<PlayerProjection> comparisonGroup) {
        return compare(signal, players, comparisonGroup, Normaliser::score);
    }

    /** How many percent of the comparison group the player is ahead of. Ties count half. */
    public Map<Integer, Double> percentiles(Signal signal, List<PlayerProjection> players,
            Predicate<PlayerProjection> comparisonGroup) {
        return compare(signal, players, comparisonGroup, Normaliser::percentile);
    }

    private static Map<Integer, Double> compare(Signal signal, List<PlayerProjection> players,
            Predicate<PlayerProjection> comparisonGroup, ToDoubleBiFunction<Double, double[]> comparison) {
        Map<Position, double[]> groups = new EnumMap<>(Position.class);
        for (Position position : Position.values()) {
            groups.put(position, players.stream()
                    .filter(player -> player.player().position() == position && comparisonGroup.test(player))
                    .map(signal::compute).filter(OptionalDouble::isPresent)
                    .mapToDouble(OptionalDouble::getAsDouble).toArray());
        }
        Map<Integer, Double> results = new HashMap<>();
        for (PlayerProjection player : players) {
            double[] group = groups.get(player.player().position());
            OptionalDouble value = signal.compute(player);
            if (value.isPresent() && group.length > 1) {
                results.put(player.player().playerCode(), comparison.applyAsDouble(value.getAsDouble(), group));
            }
        }
        return results;
    }

    private static double percentile(double value, double[] group) {
        double ahead = 0;
        for (double other : group) {
            ahead += other < value ? 1 : other == value ? 0.5 : 0;
        }
        return 100 * ahead / group.length;
    }

    private static double score(double value, double[] group) {
        double mean = 0;
        for (double other : group) {
            mean += other / group.length;
        }
        double variance = 0;
        for (double other : group) {
            variance += (other - mean) * (other - mean) / group.length;
        }
        double deviation = Math.sqrt(variance);
        // Nobody differs, so nobody stands out.
        return deviation < 1e-12 ? 0 : Math.max(-LIMIT, Math.min(LIMIT, (value - mean) / deviation));
    }
}
