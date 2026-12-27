package ie.teodor.fplscout.persistence;

import java.util.Map;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * A player who must not be stored, for example after a GDPR objection. Only {@code _id}, the player's
 * code, is entered by hand. The app adds the rest.
 *
 * @param seasons          the player's id and club by season, because some FPL bodies name players only by that id
 * @param rawCopiesCleaned true once the player has been removed from all older raw copies
 */
@Document("suppressed_players")
public record SuppressedPlayerDocument(@Id Integer code, Map<String, Known> seasons, boolean rawCopiesCleaned) {

    public record Known(int fplId, int teamCode) {
    }

    public SuppressedPlayerDocument(Integer code) {
        this(code, Map.of(), false);
    }
}
