package ie.teodor.fplscout.fplclient;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings for {@link HttpFplClient}, under {@code fplscout.fpl-client}.
 *
 * @param contactEmail   sent in the User-Agent; comes from the FPL_CONTACT_EMAIL environment variable
 * @param minInterval    smallest gap between two calls
 * @param maxAttempts    total tries per fetch, the first one included
 * @param initialBackoff wait before the first retry; it doubles for each further one
 */
@ConfigurationProperties("fplscout.fpl-client")
public record FplClientProperties(
        @DefaultValue("https://fantasy.premierleague.com/api") String baseUrl,
        @DefaultValue("") String contactEmail,
        @DefaultValue("1s") Duration minInterval,
        @DefaultValue("4") int maxAttempts,
        @DefaultValue("2s") Duration initialBackoff,
        @DefaultValue("5s") Duration connectTimeout,
        @DefaultValue("30s") Duration readTimeout
) {
}
