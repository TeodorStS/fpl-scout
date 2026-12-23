package ie.teodor.fplscout;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;

import ie.teodor.fplscout.ingestion.RawArchiveScheduler;

@Tag("integration")
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class FplscoutApplicationTests {

    @Autowired
    ApplicationContext context;

    @Test
    void startsWithTheDailyArchiveSwitchedOff() {
        assertThat(context.getBeansOfType(RawArchiveScheduler.class)).isEmpty();
    }
}
