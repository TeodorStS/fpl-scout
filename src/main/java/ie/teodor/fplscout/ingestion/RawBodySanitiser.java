package ie.teodor.fplscout.ingestion;

import java.util.Set;

import org.springframework.stereotype.Component;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.cfg.JsonNodeFeature;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** Removes injury text, photo references and private facts from an FPL body, at any depth, before it is stored. */
@Component
public class RawBodySanitiser {

    /** When this grows, raise {@code RawResponseDocument.CLEANING_RULES} too. */
    static final Set<String> BANNED_FIELDS = Set.of("news", "news_added", "photo", "scout_news_link", "scout_risks",
            "birth_date", "region", "team_join_date");

    /** Decimals are kept digit for digit, so the archive differs from the original only by what was removed. */
    static final JsonMapper MAPPER = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(JsonNodeFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .disable(JsonNodeFeature.STRIP_TRAILING_BIGDECIMAL_ZEROES)
            .build();

    /** @throws UnusableBodyException if the body is not a JSON object or array */
    public byte[] sanitise(byte[] body) {
        JsonNode root;
        try {
            root = MAPPER.readTree(body);
        } catch (JacksonException e) {
            // Jackson messages can quote the body, so the cause is deliberately not attached.
            throw new UnusableBodyException("body is not valid JSON");
        }
        if (!root.isContainer()) {
            throw new UnusableBodyException("body is not a JSON object or array");
        }
        removeBannedFields(root);
        return MAPPER.writeValueAsBytes(root);
    }

    private void removeBannedFields(JsonNode node) {
        if (node instanceof ObjectNode object) {
            object.remove(BANNED_FIELDS);
        }
        node.forEach(this::removeBannedFields);
    }

    /** Its message never contains any part of the body, so it is safe to log. */
    public static class UnusableBodyException extends RuntimeException {

        UnusableBodyException(String message) {
            super(message);
        }
    }
}
