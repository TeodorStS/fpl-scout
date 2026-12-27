package ie.teodor.fplscout.ingestion;

import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import ie.teodor.fplscout.domain.ReferenceData;
import ie.teodor.fplscout.domain.Season;
import ie.teodor.fplscout.persistence.ReferenceStore;
import ie.teodor.fplscout.persistence.SuppressedPlayers;

/**
 * Brings seasons, teams, players and fixtures up to date from the newest stored raw copies. It never
 * calls FPL, and running it again on the same copies changes nothing.
 */
@Component
public class ReferenceSync {

    private static final Logger log = LoggerFactory.getLogger(ReferenceSync.class);

    private final RawCopies rawCopies;
    private final SuppressedPlayers suppressedPlayers;
    private final ReferenceStore store;
    private final ReferenceMapper referenceMapper;
    private final ScoringRulesMapper rulesMapper;

    public ReferenceSync(RawCopies rawCopies, SuppressedPlayers suppressedPlayers, ReferenceStore store,
            ReferenceMapper referenceMapper, ScoringRulesMapper rulesMapper) {
        this.rawCopies = rawCopies;
        this.suppressedPlayers = suppressedPlayers;
        this.store = store;
        this.referenceMapper = referenceMapper;
        this.rulesMapper = rulesMapper;
    }

    /** @throws ReferenceDataException if a row can't be mapped; nothing has been overwritten then */
    public JobResult run() {
        // First and on its own, so that a problem with FPL's data can never delay a removal.
        Set<Integer> suppressed = suppressedPlayers.codes();
        store.deletePlayers(suppressed);

        Optional<RawCopies.Newest> newest = rawCopies.newest();
        if (newest.isEmpty()) {
            log.warn("Reference sync skipped: there is no usable bootstrap-static copy");
            return JobResult.NOTHING_TO_DO;
        }
        Season season = newest.get().season();
        if (newest.get().fixtures().isEmpty()) {
            log.warn("There is no fixtures copy for {} yet", season.id());
        }

        // Everything is mapped before the first write, so a bad row leaves the stored data alone.
        ReferenceData mapped = referenceMapper.map(season, newest.get().bootstrap(), newest.get().fixtures());
        ReferenceData data = new ReferenceData(season, mapped.gameweeks(), mapped.teams(),
                mapped.players().stream().filter(player -> !suppressed.contains(player.code())).toList(),
                mapped.fixtures());
        store.save(data);
        rulesMapper.map(newest.get().bootstrap().gameConfig())
                .ifPresent(rules -> store.saveScoringRules(season.id(), rules));
        log.info("Reference data synced for {}: {} teams, {} players, {} fixtures", season.id(),
                data.teams().size(), data.players().size(), data.fixtures().size());
        return JobResult.ok(Map.of("teams", data.teams().size(), "players", data.players().size(),
                "fixtures", data.fixtures().size()));
    }
}
