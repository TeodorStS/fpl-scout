package ie.teodor.fplscout.persistence;

import java.util.HashSet;
import java.util.Set;

import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Repository;

/** Reads the {@code suppressed_players} list, which is edited by hand. */
@Repository
public class SuppressedPlayers {

    private static final Logger log = LoggerFactory.getLogger(SuppressedPlayers.class);

    private final MongoTemplate mongo;

    public SuppressedPlayers(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    /**
     * The codes of all suppressed players. A mistyped entry is reported and skipped, so that it cannot
     * hold up the removal of the others.
     */
    public Set<Integer> codes() {
        Set<Integer> codes = new HashSet<>();
        for (Document entry : mongo.getCollection(mongo.getCollectionName(SuppressedPlayerDocument.class)).find()) {
            // mongosh stores a plain number as an int or a double, and NumberLong as a long.
            if (entry.get("_id") instanceof Number id && id.doubleValue() == id.intValue()) {
                codes.add(id.intValue());
            } else {
                log.error("suppressed_players has an entry whose _id is not a whole number, so nobody is suppressed "
                        + "by it. Delete it and insert the player's code without quotes");
            }
        }
        return codes;
    }
}
