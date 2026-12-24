package ie.teodor.fplscout.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/** The scoring model will be built on these types, so they must not depend on any framework or on FPL's JSON. */
class DomainIsPlainJavaTest {

    private static final Path DOMAIN = Path.of("src/main/java/ie/teodor/fplscout/domain");

    @Test
    void usesNothingButTheJdkAndItself() throws IOException {
        List<Path> files;
        try (Stream<Path> walk = Files.walk(DOMAIN)) {
            files = walk.filter(file -> file.toString().endsWith(".java")).toList();
        }
        assertThat(files).isNotEmpty();

        for (Path file : files) {
            String source = Files.readString(file);
            assertThat(source.lines().filter(line -> line.startsWith("import ")))
                    .as("imports of %s", file)
                    .allMatch(line -> line.matches("import (static )?(java|ie\\.teodor\\.fplscout\\.domain)\\..*"));
            // Fully qualified names need no import, so look for those too.
            assertThat(source).as(file.toString()).doesNotContain("org.springframework", "org.bson", "com.mongodb",
                    "jackson", "fplscout.fplclient", "fplscout.persistence", "fplscout.ingestion");
        }
    }
}
