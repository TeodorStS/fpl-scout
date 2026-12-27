package ie.teodor.fplscout.persistence;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.bson.Document;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Sort.Direction;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.ReplaceOptions;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Repository;

import ie.teodor.fplscout.scoring.Prediction;
import ie.teodor.fplscout.scoring.ScoutRun;
import ie.teodor.fplscout.scoring.ScoutRun.Type;

/**
 * The lists in {@code scout_runs}, at most one early and one final list per gameweek, and the
 * {@code predictions} behind the final ones.
 */
@Repository
public class ScoutRunStore {

    static final String RUNS = "scout_runs";
    static final String PREDICTIONS = "predictions";

    private final MongoTemplate mongo;

    public ScoutRunStore(MongoTemplate mongo) {
        this.mongo = mongo;
        mongo.indexOps(RUNS).createIndex(new Index().named("season_gameweek_type_unique").unique()
                .on("season", Direction.ASC).on("gameweek", Direction.ASC).on("type", Direction.ASC));
        mongo.indexOps(PREDICTIONS).createIndex(new Index().named("season_gameweek_player_fixture_unique").unique()
                .on("season", Direction.ASC).on("gameweek", Direction.ASC).on("playerCode", Direction.ASC)
                .on("fixtureId", Direction.ASC));
    }

    public Optional<ScoutRun> find(String season, int gameweek, Type type) {
        return Optional.ofNullable(mongo.findOne(query(key(season, gameweek, type)), ScoutRun.class, RUNS));
    }

    public boolean hasFinal(String season, int gameweek) {
        return mongo.exists(query(key(season, gameweek, Type.FINAL)), RUNS);
    }

    /** The list to show: of the newest gameweek, and the final one if there is one. */
    public Optional<ScoutRun> latest() {
        return Optional.ofNullable(mongo.findOne(newestFirst(), ScoutRun.class, RUNS));
    }

    /** The same list without its picks, which are large. */
    public Optional<ScoutRun> latestWithoutPicks() {
        Query newest = newestFirst();
        newest.fields().exclude("picks");
        return Optional.ofNullable(mongo.findOne(newest, ScoutRun.class, RUNS));
    }

    /** The final lists of a season that were made in time, newest first. Without their picks, which are large. */
    public List<ScoutRun> finalInTime(String season) {
        Query finals = query(where("season").is(season).and("type").is(Type.FINAL))
                .with(Sort.by(Direction.DESC, "gameweek"));
        finals.fields().exclude("picks");
        return mongo.find(finals, ScoutRun.class, RUNS).stream().filter(run -> !run.late()).toList();
    }

    /**
     * Saves a final list with its predictions and drops the early one. The list is written last, so an
     * interrupted write is simply repeated.
     *
     * @throws IllegalStateException if there is a final list already
     */
    public void insertFinal(ScoutRun run, List<Prediction> predictions) {
        if (hasFinal(run.season(), run.gameweek())) {
            throw new IllegalStateException("gameweek " + run.gameweek() + " has a final list");
        }
        mongo.remove(query(where("season").is(run.season()).and("gameweek").is(run.gameweek())), PREDICTIONS);
        mongo.insert(predictions, PREDICTIONS);
        mongo.insert(run, RUNS);
        mongo.remove(query(key(run.season(), run.gameweek(), Type.EARLY)), RUNS);
    }

    public void replaceEarly(ScoutRun run) {
        mongo.replace(query(key(run.season(), run.gameweek(), Type.EARLY)), run,
                ReplaceOptions.replaceOptions().upsert(), RUNS);
    }

    /** Takes these players out of every list, final ones included, and returns how many lists changed. */
    public int deletePlayers(Set<Integer> codes) {
        return codes.isEmpty() ? 0 : (int) mongo.updateMulti(query(where("picks.playerCode").in(codes)),
                new Update().pull("picks", new Document("playerCode", new Document("$in", codes))), RUNS)
                .getModifiedCount();
    }

    public int deletePredictions(Set<Integer> codes) {
        return codes.isEmpty() ? 0 : (int) mongo.remove(query(where("playerCode").in(codes)), PREDICTIONS)
                .getDeletedCount();
    }

    private static Query newestFirst() {
        // FINAL comes after EARLY in the alphabet.
        return new Query().with(Sort.by(Direction.DESC, "season", "gameweek", "type")).limit(1);
    }

    private static Criteria key(String season, int gameweek, Type type) {
        return where("season").is(season).and("gameweek").is(gameweek).and("type").is(type);
    }
}
