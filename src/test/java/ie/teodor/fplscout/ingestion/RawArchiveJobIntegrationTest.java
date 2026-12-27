package ie.teodor.fplscout.ingestion;

import static ie.teodor.fplscout.TestData.savedResponse;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DuplicateKeyException;

import ie.teodor.fplscout.TestcontainersConfiguration;
import ie.teodor.fplscout.fplclient.FplEndpoint;
import ie.teodor.fplscout.persistence.RawResponseDocument;
import ie.teodor.fplscout.persistence.RawResponseRepository;
import tools.jackson.databind.json.JsonMapper;

/** The archive job against a real MongoDB in Docker, with a fake FPL client. */
@Tag("integration")
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class RawArchiveJobIntegrationTest {

    @Autowired
    RawResponseRepository repository;
    @Autowired
    RawBodySanitiser sanitiser;
    @Autowired
    SuppressedPlayerFilter filter;
    @Autowired
    SeasonResolver seasonResolver;
    @Autowired
    JsonMapper mapper;

    private final FakeFplClient client = new FakeFplClient();

    @BeforeEach
    void serveBodiesWithBannedFields() {
        repository.deleteAll();
        // The saved file has no banned fields, so plant some made-up ones to prove they are removed.
        String bootstrap = new String(savedResponse("bootstrap-static.json"), UTF_8)
                .replace("\"web_name\":", "\"news\": \"Knee injury\", \"news_added\": \"2026-11-01\", "
                        + "\"photo\": \"1.jpg\", \"scout_news_link\": \"x\", \"scout_risks\": [], \"web_name\":");
        assertThat(bootstrap).contains("Knee injury");
        client.bodies.put(FplEndpoint.BOOTSTRAP, bootstrap.getBytes(UTF_8));
        client.bodies.put(FplEndpoint.FIXTURES, savedResponse("fixtures.json"));
    }

    @Test
    void twoRunsInOneDayLeaveOneDocumentPerEndpoint() {
        runAt("2026-11-12T09:00:00Z");
        runAt("2026-11-12T23:59:59Z");

        assertThat(repository.findAll()).extracting(RawResponseDocument::endpoint)
                .containsExactlyInAnyOrder("bootstrap-static", "fixtures");
        assertThat(client.calls).hasSize(2);
    }

    @Test
    void theNextUtcDayGetsItsOwnCopies() {
        runAt("2026-11-12T23:59:59Z");
        runAt("2026-11-13T00:00:00Z");

        assertThat(repository.count()).isEqualTo(4);
    }

    @Test
    void aLaterRunFillsInOnlyWhatFailedEarlier() {
        byte[] fixtures = client.bodies.remove(FplEndpoint.FIXTURES);
        runAt("2026-11-12T09:00:00Z");
        client.bodies.put(FplEndpoint.FIXTURES, fixtures);
        runAt("2026-11-12T10:00:00Z");

        assertThat(client.calls).containsExactly(FplEndpoint.BOOTSTRAP, FplEndpoint.FIXTURES, FplEndpoint.FIXTURES);
        assertThat(repository.findByEndpointAndFetchedOn("fixtures", "2026-11-12")).get()
                .extracting(RawResponseDocument::season).isEqualTo("2026-27");
    }

    @Test
    void theDatabaseItselfRefusesASecondCopy() {
        Instant morning = Instant.parse("2026-11-12T09:00:00Z");
        repository.insert(RawResponseDocument.of("fixtures", "2026-27", 10, morning, "[]".getBytes(UTF_8)));

        assertThatThrownBy(() -> repository.insert(RawResponseDocument.of("fixtures", "2026-27", 10,
                morning.plusSeconds(60), "[1]".getBytes(UTF_8)))).isInstanceOf(DuplicateKeyException.class);
    }

    @Test
    void theStoredCopyHasNoBannedFields() {
        runAt("2026-11-12T09:00:00Z");

        RawResponseDocument stored =
                repository.findByEndpointAndFetchedOn("bootstrap-static", "2026-11-12").orElseThrow();
        String body = new String(stored.body(), UTF_8);

        assertThat(body).contains("Haaland").doesNotContain("Knee injury");
        RawBodySanitiser.BANNED_FIELDS.forEach(field -> assertThat(body).doesNotContain("\"" + field + "\""));
        assertThat(stored.sha256()).hasSize(64);
        assertThat(stored.fetchedAt()).isEqualTo(Instant.parse("2026-11-12T09:00:00Z"));
    }

    private void runAt(String instant) {
        Clock clock = Clock.fixed(Instant.parse(instant), ZoneOffset.UTC);
        new RawArchiveJob(client, sanitiser, filter, seasonResolver, repository, mapper, clock).run();
    }
}
