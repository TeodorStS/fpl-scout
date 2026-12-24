package ie.teodor.fplscout.persistence;

import java.util.Set;
import java.util.TreeSet;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * How far the match stats of one season have come, so that a restart continues instead of starting again.
 *
 * @param backfillGameweeks the gameweeks the one-off backfill covers, fixed when it starts
 * @param loadedGameweeks   gameweeks loaded one by one after that
 * @param totalsCheckedOn   the day of the bootstrap copy whose totals were checked last
 */
@Document("match_stats_progress")
public record MatchStatsProgressDocument(@Id String season, Set<Integer> backfillGameweeks, boolean backfillDone,
        Set<Integer> loadedGameweeks, String totalsCheckedOn) {

    public static MatchStatsProgressDocument starting(String season, Set<Integer> backfillGameweeks) {
        return new MatchStatsProgressDocument(season, backfillGameweeks, false, Set.of(), null);
    }

    public MatchStatsProgressDocument withBackfillDone() {
        return new MatchStatsProgressDocument(season, backfillGameweeks, true, loadedGameweeks, totalsCheckedOn);
    }

    public MatchStatsProgressDocument withLoaded(int gameweek) {
        Set<Integer> loaded = new TreeSet<>(loadedGameweeks);
        loaded.add(gameweek);
        return new MatchStatsProgressDocument(season, backfillGameweeks, backfillDone, loaded, totalsCheckedOn);
    }

    public MatchStatsProgressDocument withTotalsCheckedOn(String day) {
        return new MatchStatsProgressDocument(season, backfillGameweeks, backfillDone, loadedGameweeks, day);
    }

    /** Whether this gameweek is stored already, or will be by the backfill. */
    public boolean covers(int gameweek) {
        return backfillGameweeks.contains(gameweek) || loadedGameweeks.contains(gameweek);
    }
}
