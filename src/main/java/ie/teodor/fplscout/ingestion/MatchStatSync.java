package ie.teodor.fplscout.ingestion;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import ie.teodor.fplscout.domain.PlayerMatchStat;
import ie.teodor.fplscout.fplclient.FplClientException;
import ie.teodor.fplscout.fplclient.dto.ElementDto;
import ie.teodor.fplscout.persistence.MatchStatStore;
import ie.teodor.fplscout.persistence.MatchStatsProgressDocument;
import ie.teodor.fplscout.persistence.SuppressedPlayers;

/**
 * Keeps one row per player per match, for final gameweeks only. It fills the season so far once, then
 * adds each gameweek when FPL has checked it, and compares the totals with FPL's own once a day.
 * Running it again when nothing is new neither calls FPL nor changes anything.
 */
@Component
public class MatchStatSync {

    private static final Logger log = LoggerFactory.getLogger(MatchStatSync.class);

    /** After this many failures in a row FPL is probably down, so the rest waits for the next run. */
    private static final int MAX_FAILURES_IN_A_ROW = 5;

    private static final int MAX_CORRECTIONS_PER_DAY = 50;

    private final RawCopies rawCopies;
    private final SuppressedPlayers suppressedPlayers;
    private final GameweekLoader loader;
    private final TeamMatchStatCalculator teamCalculator;
    private final MatchStatStore store;

    public MatchStatSync(RawCopies rawCopies, SuppressedPlayers suppressedPlayers, GameweekLoader loader,
            TeamMatchStatCalculator teamCalculator, MatchStatStore store) {
        this.rawCopies = rawCopies;
        this.suppressedPlayers = suppressedPlayers;
        this.loader = loader;
        this.teamCalculator = teamCalculator;
        this.store = store;
    }

    public JobResult run() {
        // First and on its own, so that a problem with FPL's data can never delay a removal.
        Set<Integer> suppressed = suppressedPlayers.codes();
        boolean removed = store.deletePlayers(suppressed);

        Optional<RawCopies.Newest> newest = rawCopies.newest();
        if (newest.isEmpty() || newest.get().fixtures().isEmpty()) {
            return JobResult.NOTHING_TO_DO; // The reference sync has already logged this.
        }
        SeasonState state = new SeasonState(newest.get(), suppressed,
                suppressedPlayers.clubs(newest.get().season().id()));
        Map<String, Integer> counts = new TreeMap<>();
        MatchStatsProgressDocument progress = store.progress(state.season.id()).orElseGet(() ->
                store.save(MatchStatsProgressDocument.starting(state.season.id(), state.finalGameweeks)));

        if (removed) {
            updateTeamStats(state, state.finalGameweeks);
        }
        if (!progress.backfillDone() && backfill(state, progress.backfillGameweeks(), counts)) {
            progress = store.save(progress.withBackfillDone());
        }
        for (int gameweek : state.finalGameweeks) {
            if (!progress.covers(gameweek)) {
                counts.merge("gameweekRowsLoaded", loadGameweek(state, gameweek), Integer::sum);
                progress = store.save(progress.withLoaded(gameweek));
            }
        }
        // Before the first final gameweek there are no rows, and FPL may still show last season's totals.
        if (progress.backfillDone() && !state.finalGameweeks.isEmpty() && !state.gameweekInProgress
                && !state.day.equals(progress.totalsCheckedOn())) {
            checkTotals(state, counts);
            store.save(progress.withTotalsCheckedOn(state.day));
        }
        return new JobResult(counts, counts.containsKey("playersFailed")
                ? counts.get("playersFailed") + " players could not be fetched" : null);
    }

    /** Fetches every player who has no rows yet, and says whether nobody failed. */
    private boolean backfill(SeasonState state, Set<Integer> gameweeks, Map<String, Integer> counts) {
        if (gameweeks.isEmpty()) {
            return true;
        }
        Set<Integer> stored = store.playersWithStats(state.season.id(), gameweeks);
        List<ElementDto> missing = state.players.stream().filter(player -> !stored.contains(player.code())).toList();
        log.info("Match stats backfill: fetching {} of {} players", missing.size(), state.players.size());
        int failed = fetchPlayers(state, missing, gameweeks, counts);
        updateTeamStats(state, gameweeks);
        log.info("Match stats backfill: {} players fetched, {} failed", missing.size() - failed, failed);
        return failed == 0;
    }

    private int loadGameweek(SeasonState state, int gameweek) {
        // Everything is fetched and mapped before the first write, so a failure leaves no half gameweek.
        List<PlayerMatchStat> rows = loader.loadGameweek(state, gameweek);
        store.savePlayerStats(rows);
        updateTeamStats(state, Set.of(gameweek));
        log.info("Match stats loaded for gameweek {}: {} rows", gameweek, rows.size());
        return rows.size();
    }

    /** FPL sometimes corrects a match later. Then a player's rows no longer add up to his total. */
    private void checkTotals(SeasonState state, Map<String, Integer> counts) {
        List<ElementDto> wrong = playersWithWrongTotal(state);
        if (!wrong.isEmpty()) {
            List<ElementDto> batch = wrong.stream().limit(MAX_CORRECTIONS_PER_DAY).toList();
            log.warn("Match points of {} players differ from FPL's totals; fetching {} again", wrong.size(),
                    batch.size());
            fetchPlayers(state, batch, state.finalGameweeks, counts);
            wrong = playersWithWrongTotal(state);
        }
        updateTeamStats(state, state.finalGameweeks);
        if (wrong.isEmpty()) {
            log.info("Match points of all {} players add up to FPL's totals", state.players.size());
        } else {
            log.warn("Match points still differ from FPL's totals for player codes {}",
                    wrong.stream().map(ElementDto::code).toList());
        }
    }

    private List<ElementDto> playersWithWrongTotal(SeasonState state) {
        Map<Integer, Integer> sums = store.totalPoints(state.season.id());
        return state.players.stream()
                .filter(player -> sums.getOrDefault(player.code(), 0) != player.totalPoints()).toList();
    }

    /** Fetches and stores one player at a time, so an interruption loses at most one. Returns the failures. */
    private int fetchPlayers(SeasonState state, List<ElementDto> players, Set<Integer> gameweeks,
            Map<String, Integer> counts) {
        int failed = 0;
        int inARow = 0;
        int tried = 0;
        for (ElementDto player : players) {
            if (++tried % 100 == 0) {
                log.info("Match stats: player {} of {}", tried, players.size());
            }
            try {
                store.savePlayerStats(loader.loadPlayer(state, player, gameweeks));
                counts.merge("playersFetched", 1, Integer::sum);
                inARow = 0;
            } catch (FplClientException e) {
                log.warn("Match stats of player {} not fetched: {}", player.id(), e.getMessage());
                failed++;
                counts.merge("playersFailed", 1, Integer::sum);
                if (++inARow == MAX_FAILURES_IN_A_ROW) {
                    throw new FplClientException("stopped after " + inARow + " failures in a row");
                }
            }
        }
        return failed;
    }

    private void updateTeamStats(SeasonState state, Set<Integer> gameweeks) {
        for (int gameweek : gameweeks) {
            store.saveTeamStats(teamCalculator.calculate(state, gameweek,
                    store.playerStats(state.season.id(), gameweek)));
        }
    }
}
