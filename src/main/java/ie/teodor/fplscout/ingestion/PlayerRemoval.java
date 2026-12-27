package ie.teodor.fplscout.ingestion;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import ie.teodor.fplscout.fplclient.FplEndpoint;
import ie.teodor.fplscout.persistence.RawResponseDocument;
import ie.teodor.fplscout.persistence.RawResponseRepository;
import ie.teodor.fplscout.persistence.RawResponseRepository.CopyName;
import ie.teodor.fplscout.persistence.ScoutRunStore;
import ie.teodor.fplscout.persistence.SnapshotStore;
import ie.teodor.fplscout.persistence.SuppressedPlayerDocument;
import ie.teodor.fplscout.persistence.SuppressedPlayers;

/**
 * Removes suppressed players from the snapshots, the scout lists and, once per player, from the stored raw copies.
 * {@link ReferenceSync} and {@link MatchStatSync} remove them from their own collections.
 */
@Component
public class PlayerRemoval {

    private static final Logger log = LoggerFactory.getLogger(PlayerRemoval.class);

    private final SuppressedPlayers suppressedPlayers;
    private final SnapshotStore snapshots;
    private final ScoutRunStore scoutRuns;
    private final RawResponseRepository rawResponses;
    private final SuppressedPlayerFilter filter;

    public PlayerRemoval(SuppressedPlayers suppressedPlayers, SnapshotStore snapshots, ScoutRunStore scoutRuns,
            RawResponseRepository rawResponses, SuppressedPlayerFilter filter) {
        this.suppressedPlayers = suppressedPlayers;
        this.snapshots = snapshots;
        this.scoutRuns = scoutRuns;
        this.rawResponses = rawResponses;
        this.filter = filter;
    }

    public JobResult run() {
        Set<Integer> codes = suppressedPlayers.codes();
        Map<String, Integer> counts = new TreeMap<>();
        int snapshotRows = snapshots.deletePlayers(codes);
        if (snapshotRows > 0) {
            counts.put("snapshotRowsDeleted", snapshotRows);
        }
        int changedLists = scoutRuns.deletePlayers(codes);
        if (changedLists > 0) {
            counts.put("scoutListsChanged", changedLists);
        }
        int predictions = scoutRuns.deletePredictions(codes);
        if (predictions > 0) {
            counts.put("predictionsDeleted", predictions);
        }
        List<Integer> uncleaned = suppressedPlayers.all().stream()
                .filter(player -> !player.rawCopiesCleaned()).map(SuppressedPlayerDocument::code).toList();
        if (!uncleaned.isEmpty()) {
            counts.put("rawCopiesRewritten", cleanRawCopies());
            // Only now, so that an interrupted clean-up starts again.
            uncleaned.forEach(suppressedPlayers::markRawCopiesCleaned);
        }
        return JobResult.ok(counts);
    }

    private int cleanRawCopies() {
        List<CopyName> copies = rawResponses.findAllByOrderByFetchedAtAsc();
        // Bootstrap goes first, because it shows the ids that the other bodies use.
        int rewritten = 0;
        for (boolean bootstrap : new boolean[] {true, false}) {
            for (CopyName copy : copies) {
                if (copy.getEndpoint().endsWith(FplEndpoint.BOOTSTRAP.id()) == bootstrap && clean(copy.getId())) {
                    rewritten++;
                }
            }
        }
        log.info("Removed suppressed players from {} of {} raw copies", rewritten, copies.size());
        return rewritten;
    }

    private boolean clean(String id) {
        RawResponseDocument copy = rawResponses.findById(id).orElse(null);
        if (copy == null) {
            return false;
        }
        byte[] before = copy.body();
        byte[] after = filter.apply(before, copy.season());
        if (after == before) {
            return false;
        }
        rawResponses.save(copy.withBody(after));
        return true;
    }
}
