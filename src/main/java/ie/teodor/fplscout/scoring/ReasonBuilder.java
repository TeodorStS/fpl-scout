package ie.teodor.fplscout.scoring;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import ie.teodor.fplscout.domain.PlayerSnapshot;
import ie.teodor.fplscout.domain.Position;

/** Explains a score with fixed rules: the things in which the player is furthest ahead of the others. */
class ReasonBuilder {

    private static final int MOST_DRIVERS = 3;

    /** Below this the player is hardly better than others, so it is no reason. */
    private static final double STANDS_OUT = 60;

    private static final Map<String, Driver> DRIVERS = Map.of(
            Signals.MINUTES_SECURITY, Driver.MINUTES_SECURE,
            Signals.ATTACK, Driver.UNDERLYING_ATTACK,
            Signals.FIXTURES, Driver.GOOD_FIXTURES,
            Signals.CLEAN_SHEETS, Driver.CLEAN_SHEETS,
            Signals.VALUE, Driver.GOOD_VALUE);

    private final int gameweek;

    /** @param gameweek the gameweek about to be played */
    ReasonBuilder(int gameweek) {
        this.gameweek = gameweek;
    }

    Reason explain(PlayerProjection player, Map<String, Component> components) {
        List<Driver> drivers = new ArrayList<>(components.entrySet().stream()
                .filter(part -> DRIVERS.containsKey(part.getKey()) && part.getValue().percentile() >= STANDS_OUT)
                .filter(part -> isTrueByItself(part.getKey(), part.getValue(), player))
                .sorted(Comparator.comparingDouble((Map.Entry<String, Component> part) ->
                        part.getValue().percentile()).reversed().thenComparing(Map.Entry::getKey))
                .limit(MOST_DRIVERS).map(part -> DRIVERS.get(part.getKey())).toList());
        if (Integer.valueOf(1).equals(player.player().penaltiesOrder())) {
            drivers.add(Driver.PENALTY_TAKER);
        }
        return new Reason(summary(player, components, drivers), List.copyOf(drivers), warnings(player));
    }

    /** Being ahead of most others is not enough for a sentence that would be wrong when read alone. */
    private static boolean isTrueByItself(String signal, Component part, PlayerProjection player) {
        return switch (signal) {
            case Signals.FIXTURES -> easierMatches(player) > 0;
            case Signals.VALUE -> part.value() >= 0.5;
            default -> true;
        };
    }

    private static String summary(PlayerProjection player, Map<String, Component> components, List<Driver> drivers) {
        if (drivers.isEmpty()) {
            return "Nothing stands out compared with other likely starters in this position.";
        }
        List<String> parts = drivers.stream().map(driver -> phrase(driver, player, components)).toList();
        String sentence = parts.size() == 1 ? parts.get(0)
                : String.join(", ", parts.subList(0, parts.size() - 1)) + " and " + parts.get(parts.size() - 1);
        return sentence.substring(0, 1).toUpperCase(Locale.ROOT) + sentence.substring(1) + ".";
    }

    private static String phrase(Driver driver, PlayerProjection player, Map<String, Component> components) {
        return switch (driver) {
            case MINUTES_SECURE -> format("is expected to play %.0f%% of the minutes",
                    100 * components.get(Signals.MINUTES_SECURITY).value());
            case UNDERLYING_ATTACK -> format("gets better chances to score or assist than %.0f%% of the %s who usually start",
                    Math.floor(components.get(Signals.ATTACK).percentile()),
                    plural(player.player().position()));
            case GOOD_FIXTURES -> easierMatches(player) == 1
                    ? format("has 1 easier match in the next %d", player.matches().size())
                    : format("has %d easier matches in the next %d", easierMatches(player), player.matches().size());
            case CLEAN_SHEETS -> format("has a %.0f%% chance of a clean sheet per match",
                    100 * components.get(Signals.CLEAN_SHEETS).value());
            case GOOD_VALUE -> format("is projected %.1f points more than is usual for the price over the next %d matches",
                    components.get(Signals.VALUE).value(), player.matches().size());
            case PENALTY_TAKER -> "is first choice for penalties";
        };
    }

    private List<Warning> warnings(PlayerProjection projection) {
        PlayerSnapshot player = projection.player();
        List<Warning> warnings = new ArrayList<>();
        switch (player.status()) {
            case "i" -> warnings.add(Warning.INJURED);
            case "s" -> warnings.add(Warning.SUSPENDED);
            case "u", "n" -> warnings.add(Warning.UNAVAILABLE);
            default -> {
                boolean doubt = player.chanceNextGameweek() != null && player.chanceNextGameweek() < 100;
                if (doubt || !player.status().equals("a")) {
                    warnings.add(Warning.DOUBTFUL);
                }
            }
        }
        if (projection.matches().stream().noneMatch(match -> match.match().gameweek() == gameweek)) {
            warnings.add(Warning.NO_MATCH_THIS_GAMEWEEK);
        }
        if (player.costChangeEvent() != 0) {
            warnings.add(player.costChangeEvent() > 0 ? Warning.PRICE_ROSE : Warning.PRICE_FELL);
        }
        return List.copyOf(warnings);
    }

    private static long easierMatches(PlayerProjection player) {
        return player.matches().stream().filter(match -> match.difficulty() == Difficulty.EASIER).count();
    }

    private static String plural(Position position) {
        return switch (position) {
            case GKP -> "goalkeepers";
            case DEF -> "defenders";
            case MID -> "midfielders";
            case FWD -> "forwards";
        };
    }

    /** With a fixed language, so that the server's settings can't turn 4.3 into 4,3. */
    private static String format(String text, Object... values) {
        return String.format(Locale.ROOT, text, values);
    }
}
