package ie.teodor.fplscout.ingestion;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

import ie.teodor.fplscout.TestcontainersConfiguration;
import ie.teodor.fplscout.persistence.RawResponseRepository;

/**
 * Starts the app as the server does, with collecting switched on, while every FPL call fails. The
 * empty contact email and the local address make sure no real call is possible.
 */
@Tag("integration")
@SpringBootTest(properties = {
        "fplscout.archive.enabled=true",
        "fplscout.fpl-client.contact-email=",
        "fplscout.fpl-client.base-url=http://localhost:1"})
@Import(TestcontainersConfiguration.class)
class CollectingAppStartIntegrationTest {

    @Autowired
    DataCollector collector;
    @Autowired
    ObjectProvider<DataCleaner> cleaner;
    @Autowired
    DeadlineCapture capture;
    @Autowired
    ThreadPoolTaskScheduler scheduler;
    @Autowired
    RawResponseRepository rawResponses;

    @Test
    void anFplFailureDoesNotStopTheApp() {
        assertThat(collector).isNotNull();
        // The collector deletes too, so the two never run side by side.
        assertThat(cleaner.getIfAvailable()).isNull();
        assertThat(rawResponses.count()).isZero();
    }

    @Test
    void theDeadlineCaptureHasAThreadOfItsOwn() {
        assertThat(capture).isNotNull();
        assertThat(scheduler.getScheduledThreadPoolExecutor().getCorePoolSize()).isEqualTo(2);
    }
}
