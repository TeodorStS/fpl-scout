package ie.teodor.fplscout.ingestion;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import ie.teodor.fplscout.domain.Season;
import ie.teodor.fplscout.fplclient.FplEndpoint;
import ie.teodor.fplscout.fplclient.dto.BootstrapDto;
import ie.teodor.fplscout.fplclient.dto.EventDto;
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

    /** How many copies to look back through when the newest ones can't be used. */
    private static final int MAX_COPIES = 14;

    private static final int GAMEWEEKS = 38;

    private static final Instant END_OF_TIME = Instant.parse("9999-01-01T00:00:00Z");

    private final RawResponseRepository rawResponses;
    private final SeasonResolver seasonResolver;
    private final JsonMapper jsonMapper;

    public RawCopies(RawResponseRepository rawResponses, SeasonResolver seasonResolver, JsonMapper jsonMapper) {
        this.rawResponses = rawResponses;
        this.seasonResolver = seasonResolver;
        this.jsonMapper = jsonMapper;
    }

    /**
     * @param fetchedAt when bootstrap was fetched
     * @param fixtures  empty when no copy belongs to this season, for example on its first day
     */
    public record Newest(Instant fetchedAt, Season season, BootstrapDto bootstrap, List<FixtureDto> fixtures) {
    }

    /** Empty when there is no usable bootstrap-static copy. */
    public Optional<Newest> newest() {
        return newestCopies(FplEndpoint.BOOTSTRAP)
                .map(copy -> read(copy, () -> newestCopies(FplEndpoint.FIXTURES)))
                .filter(Objects::nonNull).findFirst();
    }

    /**
     * The newest copies from before a gameweek's deadline, whether daily or taken for that deadline.
     *
     * @param after the previous deadline; older copies are about another gameweek
     */
    Optional<Newest> newestBefore(Season season, EventDto gameweek, Instant after) {
        return copiesBetween(FplEndpoint.BOOTSTRAP, gameweek, after)
                .map(copy -> read(copy, () -> copiesBetween(FplEndpoint.FIXTURES, gameweek, after)))
                .filter(copy -> copy != null && copy.season().id().equals(season.id())
                        && copy.bootstrap().events().stream()
                                .anyMatch(event -> event.id() == gameweek.id() && event.isNext()))
                .findFirst();
    }

    private Stream<RawResponseDocument> copiesBetween(FplEndpoint endpoint, EventDto gameweek, Instant after) {
        return rawResponses.findByEndpointInAndFetchedAtBetweenOrderByFetchedAtDesc(
                List.of(endpoint.id(), DeadlineCapture.copyName(gameweek.id(), endpoint)), after,
                gameweek.deadlineTime()).stream();
    }

    private Newest read(RawResponseDocument copy, Supplier<Stream<RawResponseDocument>> fixtureCopies) {
        BootstrapDto bootstrap;
        Season season;
        try {
            bootstrap = jsonMapper.readValue(copy.body(), BootstrapDto.class);
            season = seasonResolver.resolve(bootstrap);
        } catch (JacksonException | IllegalArgumentException e) {
            logUnreadable(copy, e);
            return null;
        }
        return new Newest(copy.fetchedAt(), season, bootstrap, firstFixtures(season, fixtureCopies.get()));
    }

    private List<FixtureDto> firstFixtures(Season season, Stream<RawResponseDocument> copies) {
        return copies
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
    static boolean belongTo(Season season, List<FixtureDto> fixtures) {
        Instant deadline = season.gw1Deadline();
        return fixtures.stream()
                .filter(fixture -> Integer.valueOf(1).equals(fixture.gameweek()) && fixture.kickoffTime() != null)
                .map(FixtureDto::kickoffTime)
                .anyMatch(kickoff -> !kickoff.isBefore(deadline)
                        && kickoff.isBefore(deadline.plus(Duration.ofDays(7))));
    }

    /**
     * Newest first, loaded one at a time. Copies taken before a deadline count too: they are the first to
     * show that FPL has moved it.
     */
    private Stream<RawResponseDocument> newestCopies(FplEndpoint endpoint) {
        List<String> names = Stream.concat(Stream.of(endpoint.id()), IntStream.rangeClosed(1, GAMEWEEKS)
                .mapToObj(gameweek -> DeadlineCapture.copyName(gameweek, endpoint))).toList();
        return Stream.iterate(newestBefore(names, END_OF_TIME), Optional::isPresent,
                        copy -> newestBefore(names, copy.get().fetchedAt()))
                .limit(MAX_COPIES)
                .map(Optional::get);
    }

    private Optional<RawResponseDocument> newestBefore(List<String> names, Instant moment) {
        return rawResponses.findFirstByEndpointInAndFetchedAtLessThanOrderByFetchedAtDesc(names, moment);
    }

    private static void logUnreadable(RawResponseDocument copy, Exception e) {
        // The type only: a JSON error message can quote the body.
        log.warn("The {} copy of {} is not usable: {}", copy.endpoint(), copy.fetchedOn(),
                e.getClass().getSimpleName());
    }
}
