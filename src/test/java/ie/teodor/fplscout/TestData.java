package ie.teodor.fplscout;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;

/** Loads the saved FPL responses in src/test/resources/fpl. */
public final class TestData {

    private TestData() {
    }

    public static byte[] savedResponse(String fileName) {
        try (InputStream in = TestData.class.getResourceAsStream("/fpl/" + fileName)) {
            return in.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
