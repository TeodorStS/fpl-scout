package ie.teodor.fplscout.persistence;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Repository;

import ie.teodor.fplscout.persistence.SuppressedPlayerDocument.Known;

/** Reads the {@code suppressed_players} list, which is edited by hand, and adds what the app learns. */
@Repository
public class SuppressedPlayers {

    private static final Logger log = LoggerFactory.getLogger(SuppressedPlayers.class);

    private final MongoTemplate mongo;

    public SuppressedPlayers(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    /**
     * All suppressed players. A mistyped entry is reported and skipped, so that it cannot hold up the
     * removal of the others.
     */
    public List<SuppressedPlayerDocument> all() {
        List<SuppressedPlayerDocument> players = new ArrayList<>();
        for (Document entry : mongo.getCollection(mongo.getCollectionName(SuppressedPlayerDocument.class)).find()) {
            // mongosh stores a plain number as an int or a double, and NumberLong as a long.
            if (entry.get("_id") instanceof Number id && id.doubleValue() == id.intValue()) {
                players.add(new SuppressedPlayerDocument(id.intValue(), seasons(entry),
                        entry.getBoolean("rawCopiesCleaned", false)));
            } else {
                log.error("suppressed_players has an entry whose _id is not a whole number, so nobody is suppressed "
                        + "by it. Delete it and insert the player's code without quotes");
            }
        }
        return players;
    }

    public Set<Integer> codes() {
        return all().stream().map(SuppressedPlayerDocument::code).collect(Collectors.toSet());
    }

    /** The clubs whose player rows are incomplete this season, because a player of theirs is suppressed. */
    public Set<Integer> clubs(String season) {
        return all().stream().map(player -> player.seasons().get(season)).filter(Objects::nonNull)
                .map(Known::teamCode).collect(Collectors.toSet());
    }

    public void remember(int code, String season, Known known) {
        update(code, Update.update("seasons." + season,
                new Document("fplId", known.fplId()).append("teamCode", known.teamCode())));
    }

    public void markRawCopiesCleaned(int code) {
        update(code, Update.update("rawCopiesCleaned", true));
    }

    private void update(int code, Update change) {
        // MongoDB compares numbers by value, so this also finds an _id stored as a double or a long.
        mongo.updateFirst(query(where("_id").is(code)), change, mongo.getCollectionName(SuppressedPlayerDocument.class));
    }

    private static Map<String, Known> seasons(Document entry) {
        Map<String, Known> seasons = new HashMap<>();
        if (entry.get("seasons") instanceof Document stored) {
            stored.forEach((season, value) -> {
                Document known = (Document) value;
                seasons.put(season, new Known(known.getInteger("fplId"), known.getInteger("teamCode")));
            });
        }
        return seasons;
    }
}
