package ie.teodor.fplscout.scoring;

import java.time.Duration;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.ToDoubleFunction;
import java.util.stream.Collectors;

import ie.teodor.fplscout.domain.PlayerMatchStat;
import ie.teodor.fplscout.domain.PlayerSnapshot;

/**
 * Stage 3: what a player does per 90 minutes. A few minutes prove little, so every rate starts at the
 * average of players with the same position and a similar price, and moves away from it as the player's
 * minutes add up. Statisticians call this shrinkage, or empirical Bayes.
 */
public class RateModel {

    /** A price band with less than this is too thin to be an average, so the whole position is used. */
    private static final double ENOUGH_NINETIES = 20;

    private final ModelParameters parameters;
    private final Map<Integer, Totals> totals = new HashMap<>();
    private final List<PlayerSnapshot> players;

    public RateModel(ModelParameters parameters, GameweekView view) {
        this.parameters = parameters;
        this.players = view.players();
        // FPL has counted defensive actions since 2025/26. A zero from before that means "not counted".
        Set<String> seasonsWithDefence = players.stream()
                .flatMap(player -> view.matchesOf(player.playerCode()).stream())
                .filter(match -> match.defensiveContribution() > 0).map(PlayerMatchStat::season)
                .collect(Collectors.toSet());
        for (PlayerSnapshot player : players) {
            Totals own = new Totals();
            for (PlayerMatchStat match : view.matchesOf(player.playerCode())) {
                double daysAgo = Duration.between(match.kickoff(), view.asOf()).toHours() / 24.0;
                own.add(match, parameters.weight(daysAgo, match.season().equals(view.season())),
                        seasonsWithDefence.contains(match.season()));
            }
            totals.put(player.playerCode(), own);
        }
    }

    public PlayerRates ratesOf(PlayerSnapshot player) {
        Totals own = totals.get(player.playerCode());
        Totals average = averageFor(player);
        return new PlayerRates(rate(own, average, Stat.XG), rate(own, average, Stat.XA),
                rate(own, average, Stat.SAVES), rate(own, average, Stat.YELLOW_CARDS),
                rate(own, average, Stat.DEFENSIVE_ACTIONS), rate(own, average, Stat.BONUS));
    }

    private double rate(Totals own, Totals average, Stat stat) {
        double prior = parameters.ratePriorNineties();
        double averageNineties = average.ninetiesFor(stat);
        double averageRate = averageNineties == 0 ? 0 : average.sums.get(stat) / averageNineties;
        return (own.sums.get(stat) + prior * averageRate) / (own.ninetiesFor(stat) + prior);
    }

    private Totals averageFor(PlayerSnapshot player) {
        Totals band = new Totals();
        Totals position = new Totals();
        for (PlayerSnapshot other : players) {
            if (other.position() == player.position()) {
                Totals others = totals.get(other.playerCode());
                position.add(others);
                if (Math.abs(other.priceTenths() - player.priceTenths()) <= parameters.priceBandTenths()) {
                    band.add(others);
                }
            }
        }
        return band.nineties >= ENOUGH_NINETIES ? band : position;
    }

    private enum Stat {
        XG(PlayerMatchStat::xG),
        XA(PlayerMatchStat::xA),
        SAVES(PlayerMatchStat::saves),
        YELLOW_CARDS(PlayerMatchStat::yellowCards),
        DEFENSIVE_ACTIONS(PlayerMatchStat::defensiveContribution),
        BONUS(PlayerMatchStat::bonus);

        private final ToDoubleFunction<PlayerMatchStat> of;

        Stat(ToDoubleFunction<PlayerMatchStat> of) {
            this.of = of;
        }
    }

    /** Sums in which old matches count less. */
    private static class Totals {

        private double nineties;
        /** Only from matches in which FPL counted defensive actions. */
        private double defensiveNineties;
        private final Map<Stat, Double> sums = new EnumMap<>(Stat.class);

        Totals() {
            for (Stat stat : Stat.values()) {
                sums.put(stat, 0.0);
            }
        }

        double ninetiesFor(Stat stat) {
            return stat == Stat.DEFENSIVE_ACTIONS ? defensiveNineties : nineties;
        }

        void add(PlayerMatchStat match, double weight, boolean defenceCounted) {
            nineties += weight * match.minutes() / 90;
            defensiveNineties += defenceCounted ? weight * match.minutes() / 90 : 0;
            sums.replaceAll((stat, sum) -> sum + weight * stat.of.applyAsDouble(match));
        }

        void add(Totals other) {
            nineties += other.nineties;
            defensiveNineties += other.defensiveNineties;
            sums.replaceAll((stat, sum) -> sum + other.sums.get(stat));
        }
    }
}
