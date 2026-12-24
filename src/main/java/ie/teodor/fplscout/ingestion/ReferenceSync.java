package ie.teodor.fplscout.ingestion;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import ie.teodor.fplscout.domain.ReferenceData;
import ie.teodor.fplscout.domain.Season;
import ie.teodor.fplscout.fplclient.FplEndpoint;
import ie.teodor.fplscout.fplclient.dto.BootstrapDto;
import ie.teodor.fplscout.fplclient.dto.FixtureDto;
import ie.teodor.fplscout.persistence.RawResponseDocument;
import ie.teodor.fplscout.persistence.RawResponseRepository;
import ie.teodor.fplscout.persistence.ReferenceStore;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Brings seasons, teams, players and fixtures up to date from the newest stored raw copies. It never
 * calls FPL, and running it again on the same copies changes nothing.
 */
@Component
public class ReferenceSync {

    private static final Logger log = LoggerFactory.getLogger(ReferenceSync.class);

    /** How many days' copies to look back through when the newest ones can't be used. */
    private static final int MAX_COPIES = 14;

    private final RawResponseRepository rawResponses;
    private final ReferenceStore store;
    private final SeasonResolver seasonResolver;
    private final ReferenceMapper referenceMapper;
    private final JsonMapper jsonMapper;

    public ReferenceSync(RawResponseRepository rawResponses, ReferenceStore store, SeasonResolver seasonResolver,
            ReferenceMapper referenceMapper, JsonMapper jsonMapper) {
        this.rawResponses = rawResponses;
        this.store = store;
        this.seasonResolver = seasonResolver;
        this.referenceMapper = referenceMapper;
        this.jsonMapper = jsonMapper;
    }

    /** @throws ReferenceDataException if a row can't be mapped; nothing has been overwritten then */
    public void run() {
        // First and on its own, so that a problem with FPL's data can never delay a removal.
        Set<Integer> suppressed = store.deleteSuppressedPlayers();

        Optional<Source> source = newestBootstrap();
        if (source.isEmpty()) {
            log.warn("Reference sync skipped: there is no usable bootstrap-static copy");
            return;
        }
        Season season = source.get().season();
        List<FixtureDto> fixtures = newestFixtures(season);

        // Everything is mapped before the first write, so a bad row leaves the stored data alone.
        ReferenceData mapped = referenceMapper.map(season, source.get().bootstrap(), fixtures);
        ReferenceData data = new ReferenceData(season, mapped.teams(),
                mapped.players().stream().filter(player -> !suppressed.contains(player.code())).toList(),
                mapped.fixtures());
        store.save(data);
        log.info("Reference data synced for {}: {} teams, {} players, {} fixtures", season.id(),
                data.teams().size(), data.players().size(), data.fixtures().size());
    }

    private Optional<Source> newestBootstrap() {
        return newestCopies(FplEndpoint.BOOTSTRAP).map(this::readBootstrap).filter(Objects::nonNull).findFirst();
    }

    private Source readBootstrap(RawResponseDocument copy) {
        try {
            BootstrapDto bootstrap = jsonMapper.readValue(copy.body(), BootstrapDto.class);
            return new Source(seasonResolver.resolve(bootstrap), bootstrap);
        } catch (JacksonException | IllegalArgumentException e) {
            logUnreadable(copy, e);
            return null;
        }
    }

    /** Empty when no copy belongs to this season, for example on the first day of a new one. */
    private List<FixtureDto> newestFixtures(Season season) {
        return newestCopies(FplEndpoint.FIXTURES)
                .filter(copy -> copy.season() == null || copy.season().equals(season.id()))
                .map(copy -> readFixtures(copy, season))
                .filter(Objects::nonNull)
                .findFirst()
                .orElseGet(() -> {
                    log.warn("There is no fixtures copy for {} yet", season.id());
                    return List.of();
                });
    }

    private List<FixtureDto> readFixtures(RawResponseDocument copy, Season season) {
        try {
            List<FixtureDto> fixtures = jsonMapper.readValue(copy.body(), new TypeReference<>() { });
            return copy.season() != null || startWith(season, fixtures) ? fixtures : null;
        } catch (JacksonException e) {
            logUnreadable(copy, e);
            return null;
        }
    }

    /**
     * A copy stored without a season is recognised by its content: gameweek 1 kicks off within a week
     * of that season's gameweek 1 deadline.
     */
    private static boolean startWith(Season season, List<FixtureDto> fixtures) {
        Instant deadline = season.gw1Deadline();
        return fixtures.stream()
                .filter(fixture -> Integer.valueOf(1).equals(fixture.gameweek()) && fixture.kickoffTime() != null)
                .map(FixtureDto::kickoffTime)
                .anyMatch(kickoff -> !kickoff.isBefore(deadline)
                        && kickoff.isBefore(deadline.plus(Duration.ofDays(7))));
    }

    /** Newest first, loaded one at a time. */
    private Stream<RawResponseDocument> newestCopies(FplEndpoint endpoint) {
        return Stream.iterate(rawResponses.findFirstByEndpointOrderByFetchedOnDesc(endpoint.id()),
                        Optional::isPresent,
                        copy -> rawResponses.findFirstByEndpointAndFetchedOnLessThanOrderByFetchedOnDesc(
                                endpoint.id(), copy.get().fetchedOn()))
                .limit(MAX_COPIES)
                .map(Optional::get);
    }

    private static void logUnreadable(RawResponseDocument copy, Exception e) {
        // The type only: a JSON error message can quote the body.
        log.warn("The {} copy of {} is not usable: {}", copy.endpoint(), copy.fetchedOn(),
                e.getClass().getSimpleName());
    }

    private record Source(Season season, BootstrapDto bootstrap) {
    }
}
