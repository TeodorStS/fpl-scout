package ie.teodor.fplscout.ingestion;

import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import ie.teodor.fplscout.domain.Position;
import ie.teodor.fplscout.domain.ScoringRules;
import tools.jackson.databind.JsonNode;

/**
 * Reads the scoring rules that FPL sends in bootstrap-static. It reads them field by field, so that a
 * change in their shape costs only the rules and not the whole sync.
 */
@Component
public class ScoringRulesMapper {

    private static final Logger log = LoggerFactory.getLogger(ScoringRulesMapper.class);

    /** FPL sends the points for defensive contributions but not the number of actions needed. */
    private static final Map<Position, Integer> DEFENSIVE_THRESHOLD =
            Map.of(Position.DEF, 10, Position.MID, 12, Position.FWD, 12);

    /** Empty when a rule is missing or is not a whole number. The stored rules then stay as they are. */
    public Optional<ScoringRules> map(JsonNode gameConfig) {
        JsonNode scoring = gameConfig == null ? null : gameConfig.get("scoring");
        if (scoring == null) {
            log.warn("bootstrap-static has no scoring rules");
            return Optional.empty();
        }
        try {
            return Optional.of(new ScoringRules(points(scoring, "long_play"), points(scoring, "short_play"),
                    byPosition(scoring, "goals_scored"), points(scoring, "assists"),
                    byPosition(scoring, "clean_sheets"), byPosition(scoring, "goals_conceded"),
                    points(scoring, "saves"), points(scoring, "yellow_cards"),
                    byPosition(scoring, "defensive_contribution"), DEFENSIVE_THRESHOLD));
        } catch (ReferenceDataException e) {
            log.warn("The scoring rules could not be read: {}", e.getMessage());
            return Optional.empty();
        }
    }

    private static Map<Position, Integer> byPosition(JsonNode scoring, String rule) {
        Map<Position, Integer> points = new EnumMap<>(Position.class);
        for (Position position : Position.values()) {
            points.put(position, points(scoring.path(rule), position.name()));
        }
        return points;
    }

    private static int points(JsonNode rules, String rule) {
        JsonNode value = rules.path(rule);
        if (!value.isInt()) {
            throw new ReferenceDataException("no whole number for " + rule);
        }
        return value.intValue();
    }
}
