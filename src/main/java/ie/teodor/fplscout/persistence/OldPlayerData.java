package ie.teodor.fplscout.persistence;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Repository;

/**
 * Deletes everything about players that is too old, over all collections. What clubs did stays, because it is
 * not about a person, and so does the list of suppressed players, because it must keep working.
 */
@Repository
public class OldPlayerData {

    private final MongoTemplate mongo;

    public OldPlayerData(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    /** @return how many documents were deleted, by name; empty if nothing was old enough */
    public Map<String, Integer> deleteBefore(Instant cutoff) {
        Map<String, Integer> counts = new TreeMap<>();
        delete(counts, "matchRowsDeleted", query(where("kickoff").lt(cutoff)), MatchStatStore.PLAYER_STATS);
        delete(counts, "oldSnapshotRowsDeleted", query(where("deadline").lt(cutoff)), SnapshotStore.PLAYERS);
        delete(counts, "listsDeleted", query(where("deadline").lt(cutoff)), ScoutRunStore.RUNS);
        delete(counts, "oldPredictionsDeleted", query(where("generatedAt").lt(cutoff)), ScoutRunStore.PREDICTIONS);
        List<String> over = seasonsBefore(cutoff);
        if (!over.isEmpty()) {
            delete(counts, "namesDeleted", query(where("season").in(over)),
                    mongo.getCollectionName(PlayerDocument.class));
        }
        return counts;
    }

    /** Names go when the last deadline of their season is too old, because until then newer rows need them. */
    private List<String> seasonsBefore(Instant cutoff) {
        Set<String> seasons = new HashSet<>(mongo.findDistinct("season", GameweekDocument.class, String.class));
        mongo.findDistinct(query(where("deadline").gte(cutoff)), "season", GameweekDocument.class, String.class)
                .forEach(seasons::remove);
        return List.copyOf(seasons);
    }

    private void delete(Map<String, Integer> counts, String name, Query old, String collection) {
        int deleted = (int) mongo.remove(old, collection).getDeletedCount();
        if (deleted > 0) {
            counts.put(name, deleted);
        }
    }
}
