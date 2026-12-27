package ie.teodor.fplscout.persistence;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

import java.time.Instant;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Sort.Direction;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Repository;

import ie.teodor.fplscout.domain.FixtureSnapshot;
import ie.teodor.fplscout.domain.GameweekSnapshot;
import ie.teodor.fplscout.domain.PlayerSnapshot;

/**
 * Stores the pre-deadline snapshots and looks up which deadline comes next. The domain records are
 * written as they are, so the indexes are created here.
 *
 * <p>The fixture snapshot is written last. It therefore also says that the gameweek is complete, and a
 * complete gameweek is never changed.
 */
@Repository
public class SnapshotStore {

    static final String PLAYERS = "gameweek_snapshots";
    static final String FIXTURES = "fixture_snapshots";

    private final MongoTemplate mongo;

    public SnapshotStore(MongoTemplate mongo) {
        this.mongo = mongo;
        mongo.indexOps(PLAYERS).createIndex(new Index().named("season_gameweek_player_unique").unique()
                .on("season", Direction.ASC).on("gameweek", Direction.ASC).on("playerCode", Direction.ASC));
        mongo.indexOps(PLAYERS).createIndex(new Index().named("season_gameweek_position_price")
                .on("season", Direction.ASC).on("gameweek", Direction.ASC).on("position", Direction.ASC)
                .on("priceTenths", Direction.ASC));
        mongo.indexOps(FIXTURES).createIndex(new Index().named("season_gameweek_unique").unique()
                .on("season", Direction.ASC).on("gameweek", Direction.ASC));
    }

    /** The first deadline after {@code now}, if it is at or before {@code latest}. */
    public Optional<GameweekDocument> nextDeadline(Instant now, Instant latest) {
        return Optional.ofNullable(mongo.findOne(query(where("deadline").gt(now).lte(latest))
                .with(Sort.by("deadline")).limit(1), GameweekDocument.class));
    }

    public void moveDeadline(GameweekDocument gameweek, Instant deadline) {
        mongo.updateFirst(query(where("_id").is(gameweek.id())), Update.update("deadline", deadline),
                GameweekDocument.class);
    }

    public boolean isComplete(String season, int gameweek) {
        return mongo.exists(query(gameweek(season, gameweek)), FIXTURES);
    }

    public Set<Integer> completeGameweeks(String season) {
        return new HashSet<>(mongo.findDistinct(query(where("season").is(season)), "gameweek", FIXTURES,
                Integer.class));
    }

    /** The fixture list of the last gameweek with a complete snapshot. */
    public Optional<FixtureSnapshot> newest() {
        return Optional.ofNullable(mongo.findOne(new Query().with(Sort.by(Direction.DESC, "season", "gameweek"))
                .limit(1), FixtureSnapshot.class, FIXTURES));
    }

    /**
     * Saves a gameweek unless it is complete already, and says whether it did. Synchronized, because the
     * capture and the rebuild run on different threads.
     */
    public synchronized boolean save(GameweekSnapshot snapshot) {
        FixtureSnapshot fixtures = snapshot.fixtures();
        if (isComplete(fixtures.season(), fixtures.gameweek())) {
            return false;
        }
        // Left over from a write that was interrupted.
        mongo.remove(query(gameweek(fixtures.season(), fixtures.gameweek())), PLAYERS);
        mongo.insert(snapshot.players(), PLAYERS);
        mongo.insert(fixtures, FIXTURES);
        return true;
    }

    /** Removes these players from every snapshot and returns how many rows that were. */
    public int deletePlayers(Set<Integer> codes) {
        return codes.isEmpty() ? 0 : (int) mongo.remove(query(where("playerCode").in(codes)), PlayerSnapshot.class,
                PLAYERS).getDeletedCount();
    }

    private static Criteria gameweek(String season, int gameweek) {
        return where("season").is(season).and("gameweek").is(gameweek);
    }
}
