package ie.teodor.fplscout.persistence;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Repository;

import ie.teodor.fplscout.domain.FixtureSnapshot;
import ie.teodor.fplscout.domain.PlayerMatchStat;
import ie.teodor.fplscout.domain.PlayerSnapshot;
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

    /** Empty when the gameweek has no complete snapshot or the season has no scoring rules yet. */
    public Optional<GameweekView> load(String season, int gameweek) {
        FixtureSnapshot fixtures = mongo.findOne(query(where("season").is(season).and("gameweek").is(gameweek)),
                FixtureSnapshot.class, SnapshotStore.FIXTURES);
        ScoringRulesDocument rules = mongo.findById(season, ScoringRulesDocument.class);
        // An empty list means that no fixtures copy was available, not that nobody plays.
        if (fixtures == null || fixtures.matches().isEmpty() || rules == null) {
            log.warn("There is no view of gameweek {}: fixture list {}, scoring rules {}", gameweek,
                    fixtures != null && !fixtures.matches().isEmpty(), rules != null);
            return Optional.empty();
        }
        Query upToThisGameweek = query(where("season").is(season).and("gameweek").lte(gameweek));
        Query playedBefore = query(where("season").is(season).and("kickoff").lt(fixtures.deadline()));
        return Optional.of(new InMemoryGameweekView(fixtures, rules.rules(),
                mongo.find(upToThisGameweek, PlayerSnapshot.class, SnapshotStore.PLAYERS),
                mongo.find(playedBefore, PlayerMatchStat.class, MatchStatStore.PLAYER_STATS),
                mongo.find(playedBefore, TeamMatchStat.class, MatchStatStore.TEAM_STATS)));
    }
}
