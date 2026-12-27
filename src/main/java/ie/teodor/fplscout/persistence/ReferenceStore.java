package ie.teodor.fplscout.persistence;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.data.mongodb.core.BulkOperations;
import org.springframework.data.mongodb.core.BulkOperations.BulkMode;
import org.springframework.data.mongodb.core.FindAndReplaceOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.stereotype.Repository;

import ie.teodor.fplscout.domain.ReferenceData;
import ie.teodor.fplscout.domain.ScoringRules;

/**
 * Reads and writes reference data. Each document is found by its unique key and replaced, or inserted if it is
 * new, so saving the same data twice changes nothing. Nothing is deleted except suppressed players.
 */
@Repository
public class ReferenceStore {

    private final MongoTemplate mongo;

    public ReferenceStore(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    /** Removes these players from every season. */
    public void deletePlayers(Set<Integer> codes) {
        if (!codes.isEmpty()) {
            mongo.remove(query(where("code").in(codes)), PlayerDocument.class);
        }
    }

    public void save(ReferenceData data) {
        mongo.save(SeasonDocument.of(data.season()));
        upsert(GameweekDocument.class, data.gameweeks().stream().map(GameweekDocument::of).toList(),
                gameweek -> where("season").is(gameweek.season()).and("number").is(gameweek.number()));
        upsert(TeamDocument.class, data.teams().stream().map(TeamDocument::of).toList(),
                team -> where("season").is(team.season()).and("code").is(team.code()));
        upsert(PlayerDocument.class, data.players().stream().map(PlayerDocument::of).toList(),
                player -> where("season").is(player.season()).and("code").is(player.code()));
        upsert(FixtureDocument.class, data.fixtures().stream().map(FixtureDocument::of).toList(),
                fixture -> where("season").is(fixture.season()).and("fplId").is(fixture.fplId()));
    }

    public void saveScoringRules(String season, ScoringRules rules) {
        mongo.save(new ScoringRulesDocument(season, rules));
    }

    public List<TeamDocument> teams(String season) {
        return mongo.find(query(where("season").is(season)), TeamDocument.class);
    }

    /** By player code. */
    public Map<Integer, String> playerNames(String season) {
        return mongo.find(query(where("season").is(season)), PlayerDocument.class).stream()
                .collect(Collectors.toMap(PlayerDocument::code, PlayerDocument::webName));
    }

    /** One bulk request per collection instead of hundreds of single ones. */
    private <T> void upsert(Class<T> type, List<T> documents, Function<T, Criteria> uniqueKey) {
        if (documents.isEmpty()) {
            return;
        }
        BulkOperations bulk = mongo.bulkOps(BulkMode.UNORDERED, type);
        documents.forEach(document -> bulk.replaceOne(query(uniqueKey.apply(document)), document,
                FindAndReplaceOptions.options().upsert()));
        bulk.execute();
    }
}
