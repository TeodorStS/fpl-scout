package ie.teodor.fplscout.persistence;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/** A player who must not be stored, for example after a GDPR objection. The document's _id is the player's code. */
@Document("suppressed_players")
public record SuppressedPlayerDocument(@Id Integer code) {
}
