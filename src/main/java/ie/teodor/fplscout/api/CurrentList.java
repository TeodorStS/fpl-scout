package ie.teodor.fplscout.api;

import java.util.Optional;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import ie.teodor.fplscout.persistence.ReferenceStore;
import ie.teodor.fplscout.persistence.ScoutRunStore;
import ie.teodor.fplscout.scoring.ScoutRun;

/**
 * Keeps the newest list in memory. It holds several hundred players, so reading it again for every
 * visitor would need more memory than the server gives the app. Each request still asks the database
 * whether there is a newer list, which is a small question.
 */
@Component
class CurrentList {

    /** @param run with all its picks, also suppressed ones: the caller must leave those out */
    record Entry(ScoutRun run, Names names) {
    }

    private final ScoutRunStore runs;
    private final ReferenceStore references;

    private volatile Entry newest;

    CurrentList(ScoutRunStore runs, ReferenceStore references) {
        this.runs = runs;
        this.references = references;
    }

    Entry get() {
        ScoutRun stored = found(runs.latestWithoutPicks());
        Entry known = newest;
        return known != null && isSame(known.run(), stored) ? known : load(stored);
    }

    /** One at a time, so that many visitors at once read a new list only once. */
    private synchronized Entry load(ScoutRun stored) {
        if (newest == null || !isSame(newest.run(), stored)) {
            // The newest again and not this one, because a final list may have replaced it by now.
            ScoutRun run = found(runs.latest());
            newest = new Entry(run, Names.of(references, run.season()));
        }
        return newest;
    }

    private static boolean isSame(ScoutRun one, ScoutRun other) {
        return one.gameweek() == other.gameweek() && one.type() == other.type()
                && one.season().equals(other.season()) && one.generatedAt().equals(other.generatedAt());
    }

    private static ScoutRun found(Optional<ScoutRun> run) {
        return run.orElseThrow(() ->
                new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "There is no list yet"));
    }
}
