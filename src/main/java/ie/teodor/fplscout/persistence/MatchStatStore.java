package ie.teodor.fplscout.persistence;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.bson.Document;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Sort.Direction;
import org.springframework.data.mongodb.core.BulkOperations;
import org.springframework.data.mongodb.core.BulkOperations.BulkMode;
import org.springframework.data.mongodb.core.FindAndReplaceOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.Aggregation;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.stereotype.Repository;

import ie.teodor.fplscout.domain.PlayerMatchStat;
import ie.teodor.fplscout.domain.TeamMatchStat;

/**
 * Stores match rows. The domain records are written as they are, because a separate document class
 * would repeat all their fields. That is also why the indexes are created here and not by annotations.
 */
@Repository
public class MatchStatStore {

    static final String PLAYER_STATS = "player_match_stats";
    static final String TEAM_STATS = "team_match_stats";

    private final MongoTemplate mongo;

    public MatchStatStore(MongoTemplate mongo) {
        this.mongo = mongo;
        mongo.indexOps(PLAYER_STATS).createIndex(new Index().named("season_player_fixture_unique").unique()
                .on("season", Direction.ASC).on("playerCode", Direction.ASC).on("fixtureId", Direction.ASC));
        mongo.indexOps(PLAYER_STATS).createIndex(new Index().named("season_gameweek")
                .on("season", Direction.ASC).on("gameweek", Direction.ASC));
        mongo.indexOps(TEAM_STATS).createIndex(new Index().named("season_team_fixture_unique").unique()
                .on("season", Direction.ASC).on("teamCode", Direction.ASC).on("fixtureId", Direction.ASC));
    }

    public void savePlayerStats(List<PlayerMatchStat> rows) {
        upsert(PlayerMatchStat.class, PLAYER_STATS, rows, row -> where("season").is(row.season())
                .and("playerCode").is(row.playerCode()).and("fixtureId").is(row.fixtureId()));
    }

    public void saveTeamStats(List<TeamMatchStat> rows) {
        upsert(TeamMatchStat.class, TEAM_STATS, rows, row -> where("season").is(row.season())
                .and("teamCode").is(row.teamCode()).and("fixtureId").is(row.fixtureId()));
    }

    /** Removes these players' rows from every season and says whether there were any. */
    public boolean deletePlayers(Set<Integer> codes) {
        return !codes.isEmpty()
                && mongo.remove(query(where("playerCode").in(codes)), PLAYER_STATS).getDeletedCount() > 0;
    }

    public List<PlayerMatchStat> playerStats(String season, int gameweek) {
        return mongo.find(query(where("season").is(season).and("gameweek").is(gameweek)),
                PlayerMatchStat.class, PLAYER_STATS);
    }

    /** These players' matches of the season from this moment on, soonest first. */
    public List<PlayerMatchStat> playerStatsAfter(String season, Set<Integer> codes, Instant moment) {
        return mongo.find(query(where("season").is(season).and("playerCode").in(codes).and("kickoff").gt(moment))
                .with(Sort.by("kickoff")), PlayerMatchStat.class, PLAYER_STATS);
    }

    /** The clubs' matches of the season from this moment on. A match is here once its players' rows are stored. */
    public List<TeamMatchStat> teamStatsAfter(String season, Instant moment) {
        return mongo.find(query(where("season").is(season).and("kickoff").gt(moment)), TeamMatchStat.class, TEAM_STATS);
    }

    /** The codes of players with at least one row in these gameweeks. */
    public Set<Integer> playersWithStats(String season, Set<Integer> gameweeks) {
        return new HashSet<>(mongo.findDistinct(query(where("season").is(season).and("gameweek").in(gameweeks)),
                "playerCode", PLAYER_STATS, Integer.class));
    }

    /** Points added up over all stored matches, by player code. Players without rows are absent. */
    public Map<Integer, Integer> totalPoints(String season) {
        Aggregation sums = Aggregation.newAggregation(
                Aggregation.match(where("season").is(season)),
                Aggregation.group("playerCode").sum("totalPoints").as("points"));
        return mongo.aggregate(sums, PLAYER_STATS, Document.class).getMappedResults().stream()
                .collect(Collectors.toMap(sum -> sum.getInteger("_id"), sum -> sum.getInteger("points")));
    }

    public Optional<MatchStatsProgressDocument> progress(String season) {
        return Optional.ofNullable(mongo.findById(season, MatchStatsProgressDocument.class));
    }

    public MatchStatsProgressDocument save(MatchStatsProgressDocument progress) {
        return mongo.save(progress);
    }

    private <T> void upsert(Class<T> type, String collection, List<T> rows, Function<T, Criteria> uniqueKey) {
        if (rows.isEmpty()) {
            return;
        }
        BulkOperations bulk = mongo.bulkOps(BulkMode.UNORDERED, type, collection);
        rows.forEach(row -> bulk.replaceOne(query(uniqueKey.apply(row)), row,
                FindAndReplaceOptions.options().upsert()));
        bulk.execute();
    }
}
