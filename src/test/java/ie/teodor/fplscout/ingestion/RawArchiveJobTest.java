package ie.teodor.fplscout.ingestion;

import static ie.teodor.fplscout.TestData.savedResponse;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DuplicateKeyException;

import ie.teodor.fplscout.fplclient.FplEndpoint;
import ie.teodor.fplscout.persistence.RawResponseDocument;
import ie.teodor.fplscout.persistence.RawResponseRepository;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(OutputCaptureExtension.class)
class RawArchiveJobTest {

    private final FakeFplClient client = new FakeFplClient();
    private final RawResponseRepository repository = mock();
    private final RawArchiveJob job = new RawArchiveJob(client, new RawBodySanitiser(),
            new SuppressedPlayerFilter(mock()), new SeasonResolver(), repository, JsonMapper.builder().build(),
            Clock.fixed(Instant.parse("2026-11-12T09:00:00Z"), ZoneOffset.UTC));

    @BeforeEach
    void serveTheSavedResponses() {
        client.bodies.put(FplEndpoint.BOOTSTRAP, savedResponse("bootstrap-static.json"));
        client.bodies.put(FplEndpoint.FIXTURES, savedResponse("fixtures.json"));
    }

    @Test
    void labelsBothBodiesWithTheSeasonAndCurrentGameweek() {
        job.run();

        assertThat(stored()).extracting(RawResponseDocument::endpoint, RawResponseDocument::season,
                        RawResponseDocument::gameweek, RawResponseDocument::fetchedOn)
                .containsExactly(
                        tuple("bootstrap-static", "2026-27", 10, "2026-11-12"),
                        tuple("fixtures", "2026-27", 10, "2026-11-12"));
    }

    @Test
    void failedFixturesDoNotStopBootstrap() {
        client.bodies.remove(FplEndpoint.FIXTURES);

        JobResult result = job.run();

        assertThat(stored()).extracting(RawResponseDocument::endpoint).containsExactly("bootstrap-static");
        assertThat(result).isEqualTo(new JobResult(Map.of("copiesStored", 1), "not archived: fixtures"));
    }

    @Test
    void failedBootstrapDoesNotStopFixturesWhichAreStoredWithoutASeason() {
        client.bodies.remove(FplEndpoint.BOOTSTRAP);

        job.run();

        assertThat(stored()).singleElement().satisfies(document -> {
            assertThat(document.endpoint()).isEqualTo("fixtures");
            assertThat(document.season()).isNull();
        });
    }

    @Test
    void aNonJsonBodyIsNotStoredAndNotLogged(CapturedOutput output) {
        client.bodies.put(FplEndpoint.BOOTSTRAP, "<html>Knee injury</html>".getBytes());

        job.run();

        assertThat(stored()).extracting(RawResponseDocument::endpoint).containsExactly("fixtures");
        assertThat(output).contains("bootstrap-static was not archived").doesNotContain("Knee");
    }

    @Test
    void aBootstrapTheDtosCannotReadIsStillStored() {
        client.bodies.put(FplEndpoint.BOOTSTRAP, "{\"events\":\"changed shape\"}".getBytes());

        job.run();

        assertThat(stored()).extracting(RawResponseDocument::endpoint).containsExactly("bootstrap-static", "fixtures");
    }

    @Test
    void losingARaceAgainstAnotherRunIsNotAnError(CapturedOutput output) {
        when(repository.insert(any(RawResponseDocument.class))).thenThrow(new DuplicateKeyException("duplicate"));

        job.run();

        assertThat(client.calls).containsExactly(FplEndpoint.BOOTSTRAP, FplEndpoint.FIXTURES);
        assertThat(output).doesNotContain("was not archived");
    }

    private List<RawResponseDocument> stored() {
        ArgumentCaptor<RawResponseDocument> captor = ArgumentCaptor.forClass(RawResponseDocument.class);
        verify(repository, atLeast(1)).insert(captor.capture());
        return captor.getAllValues();
    }
}
