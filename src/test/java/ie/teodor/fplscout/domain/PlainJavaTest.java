package ie.teodor.fplscout.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/** The data types, the scoring model and its backtest must not depend on any framework, on the database or on FPL's JSON. */
class PlainJavaTest {

    private static final Path ROOT = Path.of("src/main/java/ie/teodor/fplscout");

    @Test
    void theDomainUsesNothingButTheJdk() throws IOException {
        assertUsesOnly("domain", "domain");
    }

    @Test
    void theModelUsesNothingButTheJdkAndTheDomain() throws IOException {
        assertUsesOnly("scoring", "(domain|scoring)");
    }

    @Test
    void theBacktestUsesNothingButTheJdkTheDomainAndTheModel() throws IOException {
        assertUsesOnly("backtest", "(domain|scoring|backtest)");
    }

    private static void assertUsesOnly(String folder, String allowed) throws IOException {
        List<Path> files;
        try (Stream<Path> walk = Files.walk(ROOT.resolve(folder))) {
            files = walk.filter(file -> file.toString().endsWith(".java")).toList();
        }
        assertThat(files).isNotEmpty();

        for (Path file : files) {
            String source = Files.readString(file);
            assertThat(source.lines().filter(line -> line.startsWith("import ")))
                    .as("imports of %s", file)
                    .allMatch(line -> line.matches("import (static )?(java|ie\\.teodor\\.fplscout\\." + allowed + ")\\..*"));
            // Fully qualified names need no import, so look for those too.
            assertThat(source).as(file.toString()).doesNotContain("org.springframework", "org.bson", "com.mongodb",
                    "jackson", "fplscout.fplclient", "fplscout.persistence", "fplscout.ingestion");
        }
    }
}
