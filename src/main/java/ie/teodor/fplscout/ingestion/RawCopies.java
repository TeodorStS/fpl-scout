package ie.teodor.fplscout.ingestion;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import ie.teodor.fplscout.domain.Season;
import ie.teodor.fplscout.fplclient.FplEndpoint;
import ie.teodor.fplscout.fplclient.dto.BootstrapDto;
import ie.teodor.fplscout.fplclient.dto.FixtureDto;
import ie.teodor.fplscout.persistence.RawResponseDocument;
import ie.teodor.fplscout.persistence.RawResponseRepository;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Finds the newest stored bootstrap-static and fixtures copies that can be read and belong together. */
@Component
public class RawCopies {

    private static final Logger log = LoggerFactory.getLogger(RawCopies.class);

    /** How many days' copies to look back through when the newest ones can't be used. */
    private static final int MAX_COPIES = 14;

    private final RawResponseRepository rawResponses;
    private final SeasonResolver seasonResolver;
    private final JsonMapper jsonMapper;

    public RawCopies(RawResponseRepository rawResponses, SeasonResolver seasonResolver, JsonMapper jsonMapper) {
        this.rawResponses = rawResponses;
        this.seasonResolver = seasonResolver;
        this.jsonMapper = jsonMapper;
    }

    /**
     * @param day      the UTC day of the bootstrap copy, such as "2026-12-23"
     * @param fixtures empty when no copy belongs to this season, for example on its first day
     */
    public record Newest(String day, Season season, BootstrapDto bootstrap, List<FixtureDto> fixtures) {
    }

    /** Empty when there is no usable bootstrap-static copy. */
    public Optional<Newest> newest() {
        return newestCopies(FplEndpoint.BOOTSTRAP).map(this::read).filter(Objects::nonNull).findFirst();
    }

    private Newest read(RawResponseDocument copy) {
        BootstrapDto bootstrap;
        Season season;
        try {
            bootstrap = jsonMapper.readValue(copy.body(), BootstrapDto.class);
            season = seasonResolver.resolve(bootstrap);
        } catch (JacksonException | IllegalArgumentException e) {
            logUnreadable(copy, e);
            return null;
        }
        return new Newest(copy.fetchedOn(), season, bootstrap, newestFixtures(season));
    }

    private List<FixtureDto> newestFixtures(Season season) {
        return newestCopies(FplEndpoint.FIXTURES)
                .map(this::readFixtures)
                .filter(fixtures -> belongTo(season, fixtures))
                .findFirst()
                .orElse(List.of());
    }

    private List<FixtureDto> readFixtures(RawResponseDocument copy) {
        try {
            return jsonMapper.readValue(copy.body(), new TypeReference<>() { });
        } catch (JacksonException e) {
            logUnreadable(copy, e);
            return List.of();
        }
    }

    /**
     * Fixtures don't say which season they are from, and the season stored with a copy came from that
     * day's bootstrap, which FPL may have switched to the new season first. So the content decides:
     * gameweek 1 kicks off within a week of that season's gameweek 1 deadline.
     */
    private static boolean belongTo(Season season, List<FixtureDto> fixtures) {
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
}
