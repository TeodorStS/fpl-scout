package ie.teodor.fplscout.ingestion;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import ie.teodor.fplscout.persistence.SuppressedPlayerDocument;
import ie.teodor.fplscout.persistence.SuppressedPlayerDocument.Known;
import ie.teodor.fplscout.persistence.SuppressedPlayers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Takes suppressed players out of an FPL body. {@code bootstrap-static} names a player by code and by
 * this season's id, the other bodies only by that id. So the id is remembered whenever bootstrap shows it.
 */
@Component
public class SuppressedPlayerFilter {

    /** Fields of a gameweek that hold one player's id. */
    private static final List<String> GAMEWEEK_PLAYERS = List.of("most_selected", "most_transferred_in",
            "top_element", "most_captained", "most_vice_captained");

    private final SuppressedPlayers suppressedPlayers;

    public SuppressedPlayerFilter(SuppressedPlayers suppressedPlayers) {
        this.suppressedPlayers = suppressedPlayers;
    }

    /**
     * Returns the same array when there was nothing to take out.
     *
     * @param season null if unknown. The ids of every season are then taken out, which at worst also
     *               removes another player's goals from a fixture list
     */
    public byte[] apply(byte[] sanitisedBody, String season) {
        List<SuppressedPlayerDocument> suppressed = suppressedPlayers.all();
        if (suppressed.isEmpty()) {
            return sanitisedBody;
        }
        JsonNode root = RawBodySanitiser.MAPPER.readTree(sanitisedBody);
        Set<Integer> codes = suppressed.stream().map(SuppressedPlayerDocument::code).collect(Collectors.toSet());
        Set<Integer> ids = suppressed.stream()
                .flatMap(player -> known(player, season).stream()).map(Known::fplId).collect(Collectors.toSet());

        Map<Integer, Known> shown = playersIn(root, codes);
        shown.values().forEach(player -> ids.add(player.fplId()));
        if (season != null) {
            shown.forEach((code, player) -> suppressedPlayers.remember(code, season, player));
        }
        return remove(root, ids) ? RawBodySanitiser.MAPPER.writeValueAsBytes(root) : sanitisedBody;
    }

    private static Collection<Known> known(SuppressedPlayerDocument player, String season) {
        if (season == null) {
            return player.seasons().values();
        }
        Known known = player.seasons().get(season);
        return known == null ? List.of() : List.of(known);
    }

    /** By code. Only bootstrap's players have one. */
    private static Map<Integer, Known> playersIn(JsonNode root, Set<Integer> codes) {
        Map<Integer, Known> players = new HashMap<>();
        for (JsonNode element : root.path("elements")) {
            int code = element.path("code").asInt(-1);
            if (codes.contains(code)) {
                players.put(code, new Known(element.path("id").asInt(-1), element.path("team_code").asInt(-1)));
            }
        }
        return players;
    }

    private static boolean remove(JsonNode root, Set<Integer> ids) {
        boolean changed = removeWhere(root.path("elements"), "id", ids);
        for (JsonNode event : root.path("events")) {
            changed |= clearGameweek((ObjectNode) event, ids);
        }
        if (root.isArray()) {
            for (JsonNode fixture : root) {
                for (JsonNode stat : fixture.path("stats")) {
                    changed |= removeWhere(stat.path("h"), "element", ids);
                    changed |= removeWhere(stat.path("a"), "element", ids);
                }
            }
        }
        return changed;
    }

    private static boolean clearGameweek(ObjectNode event, Set<Integer> ids) {
        boolean changed = false;
        for (String field : GAMEWEEK_PLAYERS) {
            if (ids.contains(event.path(field).asInt(-1))) {
                event.putNull(field);
                changed = true;
            }
        }
        if (ids.contains(event.path("top_element_info").path("id").asInt(-1))) {
            event.putNull("top_element_info");
            changed = true;
        }
        return changed;
    }

    private static boolean removeWhere(JsonNode list, String field, Set<Integer> ids) {
        boolean changed = false;
        if (list instanceof ArrayNode array) {
            for (int i = array.size() - 1; i >= 0; i--) {
                if (ids.contains(array.get(i).path(field).asInt(-1))) {
                    array.remove(i);
                    changed = true;
                }
            }
        }
        return changed;
    }
}
