package ie.teodor.fplscout.scoring;

import java.util.List;
import java.util.OptionalDouble;
import java.util.function.Function;
import java.util.function.ToDoubleFunction;

import ie.teodor.fplscout.domain.PlayerSnapshot;
import ie.teodor.fplscout.domain.ScoringRules;

/** The signals of one gameweek. The first three make the score, the others explain it. */
public class Signals {

    static final String PROJECTED_POINTS = "projectedPoints";
    static final String VALUE = "value";
    static final String MOMENTUM = "momentum";
    static final String MINUTES_SECURITY = "minutesSecurity";
    static final String ATTACK = "attackPer90";
    static final String FIXTURES = "fixtureMultiplier";
    static final String CLEAN_SHEETS = "cleanSheetProbability";

    /** Fewer players than this in a price band say nothing about what the money normally buys. */
    private static final int ENOUGH_IN_BAND = 5;

    private final ModelParameters parameters;
    private final ScoringRules rules;
    private final List<PlayerProjection> starters;

    public Signals(ModelParameters parameters, ScoringRules rules, List<PlayerProjection> projections) {
        this.parameters = parameters;
        this.rules = rules;
        this.starters = projections.stream().filter(this::isLikelyStarter).toList();
    }

    public List<Signal> all() {
        return List.of(
                signal(PROJECTED_POINTS, PlayerProjection::points),
                value(),
                momentum(),
                signal(MINUTES_SECURITY, PlayerProjection::minutesShare),
                signal(ATTACK, player -> rules.goal().get(player.player().position()) * player.rates().xG()
                        + rules.assist() * player.rates().xA()),
                matchSignal(FIXTURES, MatchProjection::fixture),
                matchSignal(CLEAN_SHEETS, MatchProjection::cleanSheet));
    }

    /** Whether the player belongs to the group that others are measured against. */
    public boolean isLikelyStarter(PlayerProjection player) {
        return hasEnoughMatches(player) && player.minutesShare() >= parameters.likelyStarter();
    }

    private boolean hasEnoughMatches(PlayerProjection player) {
        return player.matchesConsidered() >= parameters.minimumMatches();
    }

    /** Projected points minus what a typical starter of the same position and price is projected to get. */
    private Signal value() {
        return named(VALUE, player -> {
            double[] band = starters.stream()
                    .filter(other -> other.player().position() == player.player().position()
                            && Math.abs(other.player().priceTenths() - player.player().priceTenths())
                            <= parameters.priceBandTenths())
                    .mapToDouble(PlayerProjection::points).sorted().toArray();
            if (!hasEnoughMatches(player) || band.length < ENOUGH_IN_BAND) {
                return OptionalDouble.empty();
            }
            int middle = band.length / 2;
            double median = band.length % 2 == 1 ? band[middle] : (band[middle - 1] + band[middle]) / 2;
            return OptionalDouble.of(player.points() - median);
        });
    }

    /** Net transfers in, compared with how many managers own the player already. */
    private static Signal momentum() {
        return named(MOMENTUM, player -> {
            PlayerSnapshot snapshot = player.player();
            // The added percent keeps a player whom nobody owns from getting an endless value.
            return OptionalDouble.of((snapshot.transfersInEvent() - snapshot.transfersOutEvent())
                    / (snapshot.ownershipPct() + 1));
        });
    }

    private Signal signal(String name, ToDoubleFunction<PlayerProjection> value) {
        return named(name, player -> hasEnoughMatches(player) && !player.matches().isEmpty()
                ? OptionalDouble.of(value.applyAsDouble(player)) : OptionalDouble.empty());
    }

    /** The average over the next matches. It is about the club, so it needs no matches of the player. */
    private static Signal matchSignal(String name, ToDoubleFunction<MatchProjection> value) {
        return named(name, player -> player.matches().stream().mapToDouble(value).average());
    }

    private static Signal named(String name, Function<PlayerProjection, OptionalDouble> value) {
        return new Signal() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public OptionalDouble compute(PlayerProjection player) {
                return value.apply(player);
            }
        };
    }
}
