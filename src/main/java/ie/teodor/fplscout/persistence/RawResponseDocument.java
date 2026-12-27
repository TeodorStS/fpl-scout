package ie.teodor.fplscout.persistence;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * One archived API body, already sanitised.
 *
 * @param season    for example "2026-27"; null if bootstrap-static was unusable that day
 * @param gameweek  the current gameweek when it was fetched; null before the season starts
 * @param fetchedOn the UTC day of {@code fetchedAt} as text, such as "2026-12-23". The unique index
 *                  needs a day, and text cannot shift with the server's time zone
 * @param sha256    hash of the sanitised body before compression
 * @param cleanedWith the {@link #CLEANING_RULES} it was sanitised with; null for copies from before there was a number
 */
@Document("raw_responses")
@CompoundIndex(name = "endpoint_day_unique", def = "{'endpoint': 1, 'fetchedOn': 1}", unique = true)
public record RawResponseDocument(
        @Id String id,
        String endpoint,
        String season,
        Integer gameweek,
        @Indexed Instant fetchedAt,
        String fetchedOn,
        String sha256,
        byte[] bodyGzip,
        Integer cleanedWith
) {

    /** Raise this when {@code RawBodySanitiser.BANNED_FIELDS} grows. Older copies are then cleaned again. */
    public static final int CLEANING_RULES = 2;

    public static RawResponseDocument of(String endpoint, String season, Integer gameweek, Instant fetchedAt,
            byte[] sanitisedBody) {
        String fetchedOn = fetchedAt.atZone(ZoneOffset.UTC).toLocalDate().toString();
        return new RawResponseDocument(null, endpoint, season, gameweek, fetchedAt, fetchedOn,
                sha256(sanitisedBody), gzip(sanitisedBody), CLEANING_RULES);
    }

    /** The same copy with a new body. */
    public RawResponseDocument withBody(byte[] sanitisedBody) {
        return new RawResponseDocument(id, endpoint, season, gameweek, fetchedAt, fetchedOn, sha256(sanitisedBody),
                gzip(sanitisedBody), cleanedWith);
    }

    /** The same copy after its body went through the sanitiser of today. */
    public RawResponseDocument cleanedAgain(byte[] sanitisedBody) {
        return new RawResponseDocument(id, endpoint, season, gameweek, fetchedAt, fetchedOn, sha256(sanitisedBody),
                gzip(sanitisedBody), CLEANING_RULES);
    }

    /** The unzipped body. */
    public byte[] body() {
        try (GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(bodyGzip))) {
            return in.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static byte[] gzip(byte[] body) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(out)) {
            gzip.write(body);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out.toByteArray();
    }

    private static String sha256(byte[] body) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
