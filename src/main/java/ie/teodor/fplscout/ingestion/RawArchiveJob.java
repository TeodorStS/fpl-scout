package ie.teodor.fplscout.ingestion;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;

import ie.teodor.fplscout.fplclient.FplClient;
import ie.teodor.fplscout.fplclient.FplClientException;
import ie.teodor.fplscout.fplclient.FplEndpoint;
import ie.teodor.fplscout.fplclient.dto.BootstrapDto;
import ie.teodor.fplscout.fplclient.dto.EventDto;
import ie.teodor.fplscout.ingestion.RawBodySanitiser.UnusableBodyException;
import ie.teodor.fplscout.persistence.RawResponseDocument;
import ie.teodor.fplscout.persistence.RawResponseRepository;
import tools.jackson.databind.json.JsonMapper;

/**
 * Stores one sanitised, gzipped copy of each endpoint per UTC day. Running it again on the same day
 * fetches only what is still missing.
 */
@Component
public class RawArchiveJob {

    private static final Logger log = LoggerFactory.getLogger(RawArchiveJob.class);

    private final FplClient client;
    private final RawBodySanitiser sanitiser;
    private final SuppressedPlayerFilter filter;
    private final SeasonResolver seasonResolver;
    private final RawResponseRepository repository;
    private final JsonMapper mapper;
    private final Clock clock;

    public RawArchiveJob(FplClient client, RawBodySanitiser sanitiser, SuppressedPlayerFilter filter,
            SeasonResolver seasonResolver, RawResponseRepository repository, JsonMapper mapper, Clock clock) {
        this.client = client;
        this.sanitiser = sanitiser;
        this.filter = filter;
        this.seasonResolver = seasonResolver;
        this.repository = repository;
        this.mapper = mapper;
        this.clock = clock;
    }

    public JobResult run() {
        // Bootstrap goes first: the fixtures body does not say which season or gameweek it belongs to.
        Outcome outcome = new Outcome();
        Label label = archive(FplEndpoint.BOOTSTRAP, null, outcome);
        archive(FplEndpoint.FIXTURES, label, outcome);
        return new JobResult(outcome.stored == 0 ? Map.of() : Map.of("copiesStored", outcome.stored),
                outcome.notArchived.isEmpty() ? null : "not archived: " + String.join(", ", outcome.notArchived));
    }

    /**
     * Archives one endpoint and returns the label of the stored copy. A failure is logged and ends
     * here, so one endpoint can never stop the other.
     */
    private Label archive(FplEndpoint endpoint, Label knownLabel, Outcome outcome) {
        try {
            String today = clock.instant().atZone(ZoneOffset.UTC).toLocalDate().toString();
            Optional<RawResponseDocument> existing = repository.findByEndpointAndFetchedOn(endpoint.id(), today);
            if (existing.isPresent()) {
                log.info("{} is already archived for {}", endpoint.id(), today);
                return new Label(existing.get().season(), existing.get().gameweek());
            }
            byte[] body = sanitiser.sanitise(client.fetchRaw(endpoint));
            Label label = endpoint == FplEndpoint.BOOTSTRAP ? readLabel(body) : knownLabel;
            if (label == null) {
                log.warn("{} is archived without a season, because bootstrap-static was not usable", endpoint.id());
                label = Label.UNKNOWN;
            }
            store(endpoint, label, filter.apply(body, label.season()));
            outcome.stored++;
            return label;
        } catch (FplClientException | UnusableBodyException e) {
            log.error("{} was not archived: {}", endpoint.id(), e.getMessage());
        } catch (RuntimeException e) {
            // Unexpected: log the type only, since a message could quote the body.
            log.error("{} was not archived: {}", endpoint.id(), e.getClass().getName());
        }
        outcome.notArchived.add(endpoint.id());
        return null;
    }

    private void store(FplEndpoint endpoint, Label label, byte[] body) {
        Instant fetchedAt = clock.instant();
        try {
            repository.insert(RawResponseDocument.of(endpoint.id(), label.season(), label.gameweek(), fetchedAt, body));
            log.info("{} archived for season {} gameweek {}", endpoint.id(), label.season(), label.gameweek());
        } catch (DuplicateKeyException e) {
            log.info("{} was archived by another run at the same time", endpoint.id());
        }
    }

    /** A body the DTOs cannot read is still worth keeping, so a parsing problem only costs the label. */
    private Label readLabel(byte[] bootstrapBody) {
        try {
            BootstrapDto bootstrap = mapper.readValue(bootstrapBody, BootstrapDto.class);
            Integer gameweek = bootstrap.events().stream()
                    .filter(EventDto::isCurrent)
                    .map(EventDto::id)
                    .findFirst()
                    .orElse(null);
            return new Label(seasonResolver.resolve(bootstrap).id(), gameweek);
        } catch (RuntimeException e) {
            log.warn("Could not read the season from bootstrap-static: {}", e.getClass().getSimpleName());
            return null;
        }
    }

    /** What one run has done so far. */
    private static class Outcome {

        private int stored;
        private final List<String> notArchived = new ArrayList<>();
    }

    /** {@code gameweek} is null before the season's first deadline. */
    private record Label(String season, Integer gameweek) {

        static final Label UNKNOWN = new Label(null, null);
    }
}
