package ie.teodor.fplscout.backtest;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.function.ToDoubleFunction;

import ie.teodor.fplscout.backtest.BacktestSummary.Accuracy;
import ie.teodor.fplscout.backtest.BacktestSummary.Bucket;
import ie.teodor.fplscout.backtest.BacktestSummary.FlagResult;
import ie.teodor.fplscout.backtest.BacktestSummary.Interval;
import ie.teodor.fplscout.backtest.BacktestSummary.MethodResult;
import ie.teodor.fplscout.domain.PlayerMatchStat;
import ie.teodor.fplscout.domain.Position;
import ie.teodor.fplscout.domain.TeamMatchStat;
import ie.teodor.fplscout.scoring.MatchProjection;
import ie.teodor.fplscout.scoring.ModelParameters;
import ie.teodor.fplscout.scoring.PlayerProjection;
import ie.teodor.fplscout.scoring.TeamRatings;
import ie.teodor.fplscout.scoring.TeamStrengthModel;

/** Turns a replay into numbers. */
class Metrics {

    static final int PICKS = 5;
    static final String ALL = "ALL";
    static final String RANDOM_STARTER = "RANDOM_STARTER";

    /** Fewer starters than this at a similar price are too few to compare with, so the whole position is used. */
    private static final int ENOUGH_IN_BAND = 5;

    private final ModelParameters parameters;
    private final List<Moment> moments;

    /** @param moments of one season, in order */
    Metrics(ModelParameters parameters, List<Moment> moments) {
        this.parameters = parameters;
        this.moments = moments;
    }

    BacktestSummary summary(String testSeason) {
        return new BacktestSummary(parameters.version(), parameters.tunedOn(), testSeason,
                moments.get(0).view().gameweek(), moments.get(moments.size() - 1).view().gameweek(), PICKS,
                parameters.horizonMatches(), compare(PickMethod.model(parameters), List.of(Baseline.values())),
                accuracy(), cleanSheets(), starts(), flags());
    }

    /** The first method against each of the others and against random starters. */
    List<MethodResult> compare(PickMethod model, List<? extends PickMethod> others) {
        List<MethodResult> results = new ArrayList<>();
        Map<Position, List<Round>> modelRounds = rounds(model);
        List<Map<Position, List<Round>>> otherRounds = others.stream().map(this::rounds).toList();
        for (Position position : Position.values()) {
            List<Round> own = modelRounds.get(position);
            results.add(result(position.name(), model.name(), own, null));
            for (int i = 0; i < others.size(); i++) {
                results.add(result(position.name(), others.get(i).name(), otherRounds.get(i).get(position), own));
            }
            results.add(result(position.name(), RANDOM_STARTER, random(own), own));
        }
        List<Round> own = average(modelRounds.values());
        results.add(result(ALL, model.name(), own, null));
        for (int i = 0; i < others.size(); i++) {
            results.add(result(ALL, others.get(i).name(), average(otherRounds.get(i).values()), own));
        }
        results.add(result(ALL, RANDOM_STARTER, random(own), own));
        return results;
    }

    /**
     * What one method's picks of one gameweek were worth, on average per pick.
     *
     * @param usual       the average points of all starters at the picks' prices
     * @param usualHits   how often one of those beats their median
     * @param usualValue  how far those are above their median
     * @param correlation null for random picks, which have no order
     */
    private record Round(double points, double hits, double value, double usual, double usualHits,
            double usualValue, Double correlation) {
    }

    private Map<Position, List<Round>> rounds(PickMethod method) {
        Map<Position, List<Round>> rounds = new TreeMap<>();
        for (Moment moment : moments) {
            Map<Integer, Double> scores = method.scores(moment.view(), moment.players());
            for (Position position : Position.values()) {
                List<PlayerProjection> starters = moment.starters().stream()
                        .filter(player -> player.player().position() == position).toList();
                rounds.computeIfAbsent(position, unused -> new ArrayList<>()).add(round(moment, starters, scores));
            }
        }
        return rounds;
    }

    private Round round(Moment moment, List<PlayerProjection> starters, Map<Integer, Double> scores) {
        ToDoubleFunction<PlayerProjection> score =
                player -> scores.getOrDefault(player.player().playerCode(), Double.NEGATIVE_INFINITY);
        List<PlayerProjection> picks = starters.stream().sorted(Comparator.comparingDouble(score).reversed()
                .thenComparingInt(player -> player.player().playerCode())).limit(PICKS).toList();
        List<Round> single = new ArrayList<>();
        for (PlayerProjection pick : picks) {
            double points = moment.pointsOf(pick);
            List<Double> similar = similar(pick, starters).stream().map(moment::pointsOf).toList();
            double median = Statistics.median(similar);
            single.add(new Round(points, points > median ? 1 : 0, points - median, Statistics.mean(similar),
                    share(similar, other -> other > median), Statistics.mean(similar) - median, null));
        }
        Round mean = mean(single);
        return new Round(mean.points, mean.hits, mean.value, mean.usual, mean.usualHits, mean.usualValue,
                Statistics.rankCorrelation(starters.stream().map(score::applyAsDouble).toList(),
                        starters.stream().map(moment::pointsOf).toList()));
    }

    private List<PlayerProjection> similar(PlayerProjection pick, List<PlayerProjection> starters) {
        List<PlayerProjection> band = starters.stream().filter(other -> Math.abs(other.player().priceTenths()
                - pick.player().priceTenths()) <= parameters.priceBandTenths()).toList();
        return band.size() >= ENOUGH_IN_BAND ? band : starters;
    }

    /** What picking blindly among the same kind of players gives on average, so nothing has to be drawn. */
    private static List<Round> random(List<Round> model) {
        return model.stream().map(round -> new Round(round.usual, round.usualHits, round.usualValue, 0, 0, 0, null))
                .toList();
    }

    /** One round per gameweek, in which every position counts the same. */
    private static List<Round> average(Collection<List<Round>> positions) {
        List<Round> result = new ArrayList<>();
        for (int i = 0; i < positions.iterator().next().size(); i++) {
            int index = i;
            result.add(mean(positions.stream().map(rounds -> rounds.get(index)).toList()));
        }
        return result;
    }

    private static Round mean(List<Round> rounds) {
        return new Round(mean(rounds, Round::points), mean(rounds, Round::hits), mean(rounds, Round::value),
                mean(rounds, Round::usual), mean(rounds, Round::usualHits), mean(rounds, Round::usualValue),
                rounds.stream().anyMatch(round -> round.correlation == null) ? null
                        : (Double) mean(rounds, Round::correlation));
    }

    private MethodResult result(String position, String method, List<Round> rounds, List<Round> model) {
        Round mean = mean(rounds);
        Interval advantage = null;
        if (model != null) {
            List<Double> differences = new ArrayList<>();
            for (int i = 0; i < rounds.size(); i++) {
                differences.add(model.get(i).points - rounds.get(i).points);
            }
            advantage = Statistics.interval(differences, parameters.horizonMatches());
        }
        return new MethodResult(position, method, mean.points, mean.hits, mean.value, mean.correlation, advantage);
    }

    private static <T> double mean(List<T> values, ToDoubleFunction<T> of) {
        return values.stream().mapToDouble(of).average().orElse(0);
    }

    private static double share(List<Double> values, Predicate<Double> matching) {
        return mean(values, value -> matching.test(value) ? 1 : 0);
    }

    /** A projection of a player's next match, and that match. */
    private record Guess(PlayerProjection player, double model, double lastFive, PlayerMatchStat real) {

        double modelMiss() {
            return model - real.totalPoints();
        }

        double lastFiveMiss() {
            return lastFive - real.totalPoints();
        }
    }

    private List<Guess> guesses() {
        List<Guess> guesses = new ArrayList<>();
        for (Moment moment : moments) {
            for (PlayerProjection player : moment.players()) {
                MatchProjection next = player.matches().get(0);
                // Without a row the player had left the league or changed clubs, so there is nothing to compare.
                moment.future().getOrDefault(player.player().playerCode(), List.of()).stream()
                        .filter(match -> match.fixtureId() == next.match().fixtureId()).findFirst()
                        .ifPresent(real -> guesses.add(new Guess(player, next.points(), Baseline.averagePoints(
                                Baseline.thisSeason(moment.view(), player.player()).stream().limit(5).toList()),
                                real)));
            }
        }
        return guesses;
    }

    List<Accuracy> accuracy() {
        List<Guess> guesses = guesses();
        List<Accuracy> groups = new ArrayList<>();
        groups.add(accuracy(ALL, guesses, guess -> true));
        for (Position position : Position.values()) {
            groups.add(accuracy(position.name(), guesses, guess -> guess.player.player().position() == position));
        }
        groups.add(accuracy("PLAYED_60_MINUTES", guesses, guess -> guess.real.minutes() >= 60));
        groups.add(accuracy("DID_NOT_PLAY", guesses, guess -> guess.real.minutes() == 0));
        Predicate<Guess> played = guess -> guess.real.minutes() > 0;
        groups.add(accuracy("PLAYED_UP_TO_2_POINTS", guesses,
                played.and(guess -> guess.real.totalPoints() <= 2)));
        groups.add(accuracy("PLAYED_3_TO_4_POINTS", guesses,
                played.and(guess -> guess.real.totalPoints() == 3 || guess.real.totalPoints() == 4)));
        groups.add(accuracy("PLAYED_5_OR_MORE_POINTS", guesses, played.and(guess -> guess.real.totalPoints() >= 5)));
        return groups;
    }

    private static Accuracy accuracy(String group, List<Guess> all, Predicate<Guess> belongs) {
        List<Guess> guesses = all.stream().filter(belongs).toList();
        return new Accuracy(group, guesses.size(),
                Math.sqrt(mean(guesses, guess -> guess.modelMiss() * guess.modelMiss())),
                Math.sqrt(mean(guesses, guess -> guess.lastFiveMiss() * guess.lastFiveMiss())),
                mean(guesses, guess -> Math.abs(guess.modelMiss())),
                mean(guesses, guess -> Math.abs(guess.lastFiveMiss())), mean(guesses, Guess::modelMiss));
    }

    private record Chance(double predicted, boolean happened) {
    }

    /** One prediction per club and gameweek. */
    private List<Bucket> cleanSheets() {
        List<Chance> chances = new ArrayList<>();
        for (Moment moment : moments) {
            Map<Integer, MatchProjection> next = new TreeMap<>();
            moment.players().forEach(player -> next.put(player.player().teamCode(), player.matches().get(0)));
            next.forEach((team, match) -> {
                TeamMatchStat real = moment.results().get(team);
                chances.add(new Chance(match.cleanSheet(), real.goalsAgainst() == 0));
            });
        }
        return buckets(chances);
    }

    private List<Bucket> starts() {
        return buckets(guesses().stream().map(guess -> new Chance(
                guess.player.matches().get(0).minutes().starts(), guess.real.started())).toList());
    }

    private static List<Bucket> buckets(List<Chance> chances) {
        Map<Integer, List<Chance>> buckets = new TreeMap<>();
        chances.forEach(chance -> buckets.computeIfAbsent(Math.min(9, (int) (chance.predicted * 10)),
                tenth -> new ArrayList<>()).add(chance));
        return buckets.entrySet().stream().map(bucket -> new Bucket(bucket.getKey() / 10.0,
                bucket.getValue().size(), mean(bucket.getValue(), Chance::predicted),
                mean(bucket.getValue(), chance -> chance.happened ? 1 : 0))).toList();
    }

    private List<FlagResult> flags() {
        Map<Flag, List<Double>> extra = new TreeMap<>();
        Map<Flag, Integer> flagged = new TreeMap<>();
        TeamStrengthModel strength = new TeamStrengthModel(parameters);
        for (Moment moment : moments) {
            TeamRatings ratings = strength.fit(moment.view().teamMatches(), moment.view().season(),
                    moment.view().asOf());
            for (Flag flag : Flag.values()) {
                List<Double> with = new ArrayList<>();
                List<Double> without = new ArrayList<>();
                for (PlayerProjection player : moment.starters()) {
                    boolean up = flag.isUp(moment.view(), ratings, player,
                            Baseline.thisSeason(moment.view(), player.player()));
                    (up ? with : without).add(moment.pointsOf(player) - player.points());
                }
                flagged.merge(flag, with.size(), Integer::sum);
                if (!with.isEmpty() && !without.isEmpty()) {
                    extra.computeIfAbsent(flag, unused -> new ArrayList<>())
                            .add(Statistics.mean(with) - Statistics.mean(without));
                }
            }
        }
        List<FlagResult> results = new ArrayList<>();
        extra.forEach((flag, differences) -> results.add(new FlagResult(flag.name(), flagged.get(flag),
                Statistics.interval(differences, parameters.horizonMatches()))));
        return results;
    }
}
