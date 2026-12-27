package ie.teodor.fplscout.backtest;

import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.IntStream;

import ie.teodor.fplscout.domain.PlayerMatchStat;
import ie.teodor.fplscout.domain.Position;
import ie.teodor.fplscout.scoring.BonusWeights;
import ie.teodor.fplscout.scoring.Correction;
import ie.teodor.fplscout.scoring.ModelParameters;
import ie.teodor.fplscout.scoring.PlayerProjection;

/**
 * Looks for better settings on past seasons. It changes one setting at a time and keeps a change that brings
 * the projections closer to the real points. It must never see the season that tests the model.
 */
public class Tuner {

    /** Few values, far apart: a finer search would only fit the chance results of these seasons. */
    private static final Map<String, List<Object>> CHOICES = new LinkedHashMap<>();

    static {
        CHOICES.put("xgShare", List.of(0.5, 0.7, 0.85, 1.0));
        CHOICES.put("halfLifeDays", List.of(60.0, 90.0, 120.0, 180.0, 270.0));
        CHOICES.put("lastSeasonWeight", List.of(0.0, 0.25, 0.5, 1.0));
        CHOICES.put("teamPriorMatches", List.of(1.0, 3.0, 6.0));
        CHOICES.put("startMatches", List.of(5, 8, 12));
        CHOICES.put("startDecay", List.of(0.7, 0.8, 0.9));
        CHOICES.put("startPrior", List.of(0.3, 1.0));
        CHOICES.put("minutesPrior", List.of(1.0, 2.0, 4.0));
        CHOICES.put("ratePriorNineties", List.of(3.0, 6.0, 10.0, 15.0));
    }

    /** Projection, value and momentum. The first one is what the app started with. */
    private static final List<double[]> SCORE_WEIGHTS = List.of(new double[]{0.70, 0.25, 0.05},
            new double[]{1, 0, 0}, new double[]{0.85, 0.15, 0}, new double[]{0.75, 0.25, 0},
            new double[]{0.5, 0.5, 0}, new double[]{0.85, 0, 0.15}, new double[]{0.6, 0.25, 0.15});

    /** Regular players are judged, because guessing zero for everybody on the bench is easy. */
    private static final double REGULAR_MINUTES = 45;

    private final List<ArchiveSeason> seasons;
    private final Consumer<String> report;

    /** @param seasons in order; each one also serves as the season before the next */
    public Tuner(List<ArchiveSeason> seasons, Consumer<String> report) {
        this.seasons = seasons;
        this.report = report;
    }

    public ModelParameters tune(ModelParameters start, String version) {
        ModelParameters best = with(with(start, "version", version), "tunedOn",
                seasons.stream().map(ArchiveSeason::id).toList());
        best = searchSettings(best);
        best = withBonusWeights(best);
        best = withCorrections(best);
        return withScoreWeights(best);
    }

    private ModelParameters searchSettings(ModelParameters start) {
        ModelParameters best = start;
        double lowest = error(replay(best));
        report.accept("start: average miss (RMSE) over the horizon %.4f".formatted(lowest));
        boolean changed = true;
        while (changed) {
            changed = false;
            for (Map.Entry<String, List<Object>> setting : CHOICES.entrySet()) {
                for (Object value : setting.getValue()) {
                    ModelParameters candidate = with(best, setting.getKey(), value);
                    if (candidate.equals(best)) {
                        continue;
                    }
                    double error = error(replay(candidate));
                    report.accept("%s = %s: %.4f".formatted(setting.getKey(), value, error));
                    if (error < lowest) {
                        lowest = error;
                        best = candidate;
                        changed = true;
                    }
                }
            }
        }
        return best;
    }

    /** Kept only if weights from the other seasons help in each season on average. */
    private ModelParameters withBonusWeights(ModelParameters current) {
        return ifItHelps("bonus weights", current,
                training -> with(current, "bonusWeights", bonusWeights(training)));
    }

    private ModelParameters withCorrections(ModelParameters current) {
        List<List<Moment>> replayed = replay(current);
        return ifItHelps("corrections", current, training -> with(current, "corrections",
                corrections(training.stream().map(seasons::indexOf).map(replayed::get).toList())));
    }

    private ModelParameters ifItHelps(String what, ModelParameters current,
            Function<List<ArchiveSeason>, ModelParameters> fit) {
        List<List<Moment>> without = replay(current);
        List<List<Moment>> with = IntStream.range(0, seasons.size()).mapToObj(left -> {
            List<ArchiveSeason> training = new ArrayList<>(seasons);
            training.remove(left);
            return replay(fit.apply(training), left);
        }).toList();
        report.accept("without %s: %.4f, with them, fitted on the other seasons: %.4f".formatted(what,
                error(without), error(with)));
        return error(with) < error(without) ? fit.apply(seasons) : current;
    }

    static Map<Position, BonusWeights> bonusWeights(List<ArchiveSeason> training) {
        Map<Position, List<double[]>> inputs = new EnumMap<>(Position.class);
        Map<Position, List<Double>> bonus = new EnumMap<>(Position.class);
        for (ArchiveSeason season : training) {
            Map<Integer, Position> positions = new LinkedHashMap<>();
            season.snapshots().values().forEach(players ->
                    players.forEach(player -> positions.put(player.playerCode(), player.position())));
            for (PlayerMatchStat match : season.playerMatches()) {
                if (match.minutes() > 0) {
                    Position position = positions.get(match.playerCode());
                    inputs.computeIfAbsent(position, unused -> new ArrayList<>()).add(new double[]{
                            match.minutes() / 90.0, match.goals(), match.assists(), match.cleanSheet() ? 1 : 0});
                    bonus.computeIfAbsent(position, unused -> new ArrayList<>()).add((double) match.bonus());
                }
            }
        }
        Map<Position, BonusWeights> weights = new EnumMap<>(Position.class);
        inputs.forEach((position, rows) -> {
            double[] fitted = Statistics.leastSquares(rows, bonus.get(position));
            weights.put(position, new BonusWeights(rounded(fitted[0]), rounded(fitted[1]), rounded(fitted[2]),
                    rounded(fitted[3])));
        });
        return weights;
    }

    private static Map<Position, Correction> corrections(List<List<Moment>> training) {
        Map<Position, Correction> corrections = new EnumMap<>(Position.class);
        for (Position position : Position.values()) {
            List<double[]> inputs = new ArrayList<>();
            List<Double> points = new ArrayList<>();
            training.forEach(moments -> moments.forEach(moment -> regulars(moment).stream()
                    .filter(player -> player.player().position() == position).forEach(player -> {
                        inputs.add(new double[]{player.matches().stream()
                                .mapToDouble(match -> match.minutes().plays()).sum(), player.points()});
                        points.add(moment.pointsOf(player));
                    })));
            double[] fitted = Statistics.leastSquares(inputs, points);
            corrections.put(position, new Correction(rounded(fitted[0]), rounded(fitted[1])));
        }
        return corrections;
    }

    /**
     * The weights of the score don't change the projections, so they are judged by the picks. Picks are few and
     * lucky, so the start stays unless another choice is better beyond doubt.
     */
    private ModelParameters withScoreWeights(ModelParameters current) {
        List<List<Moment>> replayed = replay(current);
        ModelParameters best = current;
        double most = 0;
        for (double[] weights : SCORE_WEIGHTS) {
            ModelParameters candidate = with(with(with(current, "projectionWeight", weights[0]),
                    "valueWeight", weights[1]), "momentumWeight", weights[2]);
            List<BacktestSummary.Interval> advantages = replayed.stream()
                    .map(moments -> new Metrics(current, moments).compare(PickMethod.model(candidate),
                            List.of(PickMethod.model(current))).stream()
                            .filter(result -> result.position().equals(Metrics.ALL) && result.modelAdvantage() != null)
                            .findFirst().orElseThrow().modelAdvantage()).toList();
            double mean = advantages.stream().mapToDouble(BacktestSummary.Interval::mean).average().orElseThrow();
            report.accept("score weights %s: %+.3f points per pick, seasons %s".formatted(Arrays.toString(weights),
                    mean, advantages.stream().map(one -> "%+.2f (%+.2f to %+.2f)".formatted(one.mean(), one.low(),
                            one.high())).toList()));
            boolean everySeason = advantages.stream().allMatch(advantage -> advantage.mean() > 0);
            boolean clear = advantages.stream().filter(advantage -> advantage.low() > 0).count() * 2
                    > advantages.size();
            if (everySeason && clear && mean > most) {
                most = mean;
                best = candidate;
            }
        }
        return best;
    }

    private List<List<Moment>> replay(ModelParameters parameters) {
        return IntStream.range(0, seasons.size()).mapToObj(index -> replay(parameters, index)).toList();
    }

    private List<Moment> replay(ModelParameters parameters, int index) {
        return new Backtest(parameters).replay(seasons.get(index), index == 0 ? null : seasons.get(index - 1));
    }

    /** RMSE of the points over the horizon. Every season counts the same. */
    private static double error(List<List<Moment>> replayed) {
        return replayed.stream().mapToDouble(moments -> Math.sqrt(moments.stream()
                .flatMap(moment -> regulars(moment).stream()
                        .map(player -> Math.pow(player.points() - moment.pointsOf(player), 2)))
                .mapToDouble(Double::doubleValue).average().orElseThrow())).average().orElseThrow();
    }

    /** Chosen by past minutes and not by the model, so that every setting is judged on the same players. */
    private static List<PlayerProjection> regulars(Moment moment) {
        return moment.players().stream().filter(player -> Baseline.thisSeason(moment.view(), player.player())
                .stream().limit(4).mapToInt(PlayerMatchStat::minutes).average().orElse(0) >= REGULAR_MINUTES).toList();
    }

    private static double rounded(double value) {
        return Math.round(value * 1000) / 1000.0;
    }

    /** A copy with one value changed. */
    public static ModelParameters with(ModelParameters parameters, String name, Object value) {
        try {
            RecordComponent[] parts = ModelParameters.class.getRecordComponents();
            Class<?>[] types = new Class<?>[parts.length];
            Object[] values = new Object[parts.length];
            boolean found = false;
            for (int i = 0; i < parts.length; i++) {
                types[i] = parts[i].getType();
                boolean wanted = parts[i].getName().equals(name);
                values[i] = wanted ? value : parts[i].getAccessor().invoke(parameters);
                found |= wanted;
            }
            if (!found) {
                throw new IllegalArgumentException("There is no setting " + name);
            }
            return ModelParameters.class.getDeclaredConstructor(types).newInstance(values);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
