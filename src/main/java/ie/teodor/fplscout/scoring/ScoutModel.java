package ie.teodor.fplscout.scoring;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;

import ie.teodor.fplscout.domain.Position;

/** Puts the whole model together: projects every player, scores them and says why. */
public class ScoutModel {

    private final ModelParameters parameters;
    private final Normaliser normaliser = new Normaliser();

    public ScoutModel(ModelParameters parameters) {
        this.parameters = parameters;
    }

    public String version() {
        return parameters.version();
    }

    public int horizonMatches() {
        return parameters.horizonMatches();
    }

    public List<PlayerProjection> project(GameweekView view) {
        return new PointsModel(parameters).project(view, parameters.horizonMatches());
    }

    /** One for every player and match, also for players with too little data for the list. */
    public List<Prediction> predictions(List<PlayerProjection> players, Instant generatedAt) {
        return players.stream().flatMap(player -> player.matches().stream()
                .map(match -> Prediction.of(player, match, version(), generatedAt))).toList();
    }

    public List<ScoredPlayer> rank(GameweekView view) {
        return rank(view, project(view));
    }

    /** Best first. Players with too little data are not in the list. */
    public List<ScoredPlayer> rank(GameweekView view, List<PlayerProjection> players) {
        Signals signals = new Signals(parameters, view.rules(), players);
        Map<String, Map<Integer, Double>> scores = new LinkedHashMap<>();
        Map<String, Map<Integer, Double>> percentiles = new LinkedHashMap<>();
        for (Signal signal : signals.all()) {
            scores.put(signal.name(), normaliser.normalise(signal, players, signals::isLikelyStarter));
            percentiles.put(signal.name(), normaliser.percentiles(signal, players, signals::isLikelyStarter));
        }

        ReasonBuilder reasons = new ReasonBuilder(view.gameweek());
        List<ScoredPlayer> ranked = new ArrayList<>();
        for (PlayerProjection player : players) {
            int code = player.player().playerCode();
            Double projection = scores.get(Signals.PROJECTED_POINTS).get(code);
            if (projection == null) {
                continue;
            }
            // Without players of a similar price the value is unknown. Zero means average, so it changes nothing.
            double score = parameters.projectionWeight() * projection
                    + parameters.valueWeight() * scores.get(Signals.VALUE).getOrDefault(code, 0.0)
                    + parameters.momentumWeight() * scores.get(Signals.MOMENTUM).getOrDefault(code, 0.0);
            Map<String, Component> components = components(signals, percentiles, player);
            ranked.add(new ScoredPlayer(code, player.player().teamCode(), player.player().position(),
                    player.player().priceTenths(), player.player().ownershipPct(), score, player.points(), components,
                    reasons.explain(player, components),
                    player.matches().stream().map(match -> new ScoredPlayer.Upcoming(match.match().gameweek(),
                            match.match().opponentCode(), match.match().home(), match.difficulty())).toList()));
        }
        // The code decides between equal scores, so that the order never depends on the database.
        ranked.sort(Comparator.comparingDouble(ScoredPlayer::score).reversed()
                .thenComparingInt(ScoredPlayer::playerCode));
        return ranked;
    }

    private static Map<String, Component> components(Signals signals, Map<String, Map<Integer, Double>> percentiles,
            PlayerProjection player) {
        Map<String, Component> components = new LinkedHashMap<>();
        for (Signal signal : signals.all()) {
            OptionalDouble value = signal.compute(player);
            Double percentile = percentiles.get(signal.name()).get(player.player().playerCode());
            if (value.isPresent() && percentile != null && fits(signal.name(), player.player().position())) {
                components.put(signal.name(), new Component(value.getAsDouble(), percentile));
            }
        }
        return components;
    }

    private static boolean fits(String signal, Position position) {
        return switch (signal) {
            case Signals.PROJECTED_POINTS -> false; // It has a field of its own.
            case Signals.ATTACK -> position != Position.GKP;
            case Signals.CLEAN_SHEETS -> position == Position.GKP || position == Position.DEF;
            default -> true;
        };
    }
}
