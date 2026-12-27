package ie.teodor.fplscout.persistence;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Repository;

import ie.teodor.fplscout.domain.FixtureSnapshot;
import ie.teodor.fplscout.domain.GameweekSnapshot;
import ie.teodor.fplscout.domain.PlayerMatchStat;
import ie.teodor.fplscout.domain.PlayerSnapshot;
import ie.teodor.fplscout.domain.Season;
import ie.teodor.fplscout.domain.TeamMatchStat;
import ie.teodor.fplscout.scoring.GameweekView;
import ie.teodor.fplscout.scoring.InMemoryGameweekView;

/** Loads the model's view of a gameweek from the stored snapshots and match stats. */
@Repository
public class MongoGameweekViews {

    private static final Logger log = LoggerFactory.getLogger(MongoGameweekViews.class);

    private final MongoTemplate mongo;

    public MongoGameweekViews(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    /** The view of a stored snapshot. Empty when it is missing or incomplete, or there are no scoring rules yet. */
    public Optional<GameweekView> load(String season, int gameweek) {
        Query ofGameweek = query(where("season").is(season).and("gameweek").is(gameweek));
        FixtureSnapshot fixtures = mongo.findOne(ofGameweek, FixtureSnapshot.class, SnapshotStore.FIXTURES);
        if (fixtures == null) {
            log.warn("There is no snapshot of gameweek {}", gameweek);
            return Optional.empty();
        }
        return load(new GameweekSnapshot(fixtures,
                mongo.find(ofGameweek, PlayerSnapshot.class, SnapshotStore.PLAYERS)));
    }

    /** The view of a snapshot that is not stored, together with the stored matches and earlier snapshots. */
    public Optional<GameweekView> load(GameweekSnapshot snapshot) {
        FixtureSnapshot fixtures = snapshot.fixtures();
        ScoringRulesDocument rules = mongo.findById(fixtures.season(), ScoringRulesDocument.class);
        // An empty list means that no fixtures copy was available, not that nobody plays.
        if (fixtures.matches().isEmpty() || rules == null) {
            log.warn("There is no view of gameweek {}: fixture list {}, scoring rules {}", fixtures.gameweek(),
                    !fixtures.matches().isEmpty(), rules != null);
            return Optional.empty();
        }
        Query earlier = query(where("season").is(fixtures.season()).and("gameweek").lt(fixtures.gameweek()));
        // Last season's matches too, because they are a start for the clubs and players of this one.
        Query playedBefore = query(where("season").in(Season.before(fixtures.season()), fixtures.season())
                .and("kickoff").lt(fixtures.deadline()));
        List<PlayerSnapshot> players = new ArrayList<>(snapshot.players());
        players.addAll(mongo.find(earlier, PlayerSnapshot.class, SnapshotStore.PLAYERS));
        return Optional.of(new InMemoryGameweekView(fixtures, rules.rules(), players,
                mongo.find(playedBefore, PlayerMatchStat.class, MatchStatStore.PLAYER_STATS),
                mongo.find(playedBefore, TeamMatchStat.class, MatchStatStore.TEAM_STATS)));
    }
}
