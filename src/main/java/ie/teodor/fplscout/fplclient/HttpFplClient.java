package ie.teodor.fplscout.fplclient;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import ie.teodor.fplscout.fplclient.dto.BootstrapDto;
import ie.teodor.fplscout.fplclient.dto.FixtureDto;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Polite HTTP access to the FPL API: spaced-out calls, a bounded number of retries with growing
 * waits on 429, 5xx and network errors, and a User-Agent that says who is calling.
 */
@Component
public class HttpFplClient implements FplClient {

    private static final Logger log = LoggerFactory.getLogger(HttpFplClient.class);

    private final FplClientProperties properties;
    private final JsonMapper mapper;
    private final Sleeper sleeper;
    private final RestClient http;

    private Long lastCallNanos;

    @Autowired
    public HttpFplClient(FplClientProperties properties, JsonMapper mapper) {
        this(properties, mapper, duration -> Thread.sleep(duration.toMillis()));
    }

    HttpFplClient(FplClientProperties properties, JsonMapper mapper, Sleeper sleeper) {
        this.properties = properties;
        this.mapper = mapper;
        this.sleeper = sleeper;

        HttpClient jdkClient = HttpClient.newBuilder().connectTimeout(properties.connectTimeout()).build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(jdkClient);
        requestFactory.setReadTimeout(properties.readTimeout());
        requestFactory.enableCompression(true);
        this.http = RestClient.builder().baseUrl(properties.baseUrl()).requestFactory(requestFactory).build();
    }

    @Override
    public BootstrapDto fetchBootstrap() {
        return parse(FplEndpoint.BOOTSTRAP, new TypeReference<>() { });
    }

    @Override
    public List<FixtureDto> fetchFixtures() {
        return parse(FplEndpoint.FIXTURES, new TypeReference<>() { });
    }

    /** Synchronized so that two callers can never exceed the rate limit together. */
    @Override
    public synchronized byte[] fetchRaw(FplEndpoint endpoint) {
        if (properties.contactEmail().isBlank()) {
            throw new FplClientException("Refusing to call FPL: set the FPL_CONTACT_EMAIL environment variable");
        }
        Duration backoff = properties.initialBackoff();
        for (int attempt = 1; ; attempt++) {
            waitForTurn();
            String problem;
            try {
                Reply reply = call(endpoint);
                if (reply.status() == 200) {
                    return reply.body();
                }
                problem = "HTTP " + reply.status();
                if (reply.status() != 429 && reply.status() < 500) {
                    throw new FplClientException(endpoint.id() + " failed: " + problem);
                }
            } catch (ResourceAccessException e) {
                problem = "network error (" + e.getMostSpecificCause().getClass().getSimpleName() + ")";
            }
            if (attempt >= properties.maxAttempts()) {
                throw new FplClientException(endpoint.id() + " failed after " + attempt + " attempts: " + problem);
            }
            log.warn("{} attempt {} failed: {}. Retrying in {}", endpoint.id(), attempt, problem, backoff);
            sleep(backoff);
            backoff = backoff.multipliedBy(2);
        }
    }

    private Reply call(FplEndpoint endpoint) {
        return http.get()
                .uri(endpoint.path())
                .accept(MediaType.APPLICATION_JSON)
                .header(HttpHeaders.USER_AGENT, "FPL-Scout/0.1 (personal non-commercial project; contact: "
                        + properties.contactEmail().strip() + ")")
                .exchange((request, response) ->
                        new Reply(response.getStatusCode().value(), response.getBody().readAllBytes()));
    }

    private <T> T parse(FplEndpoint endpoint, TypeReference<T> type) {
        byte[] body = fetchRaw(endpoint);
        try {
            return mapper.readValue(body, type);
        } catch (JacksonException e) {
            // Jackson messages can quote the body, so the cause is deliberately not attached.
            throw new FplClientException(endpoint.id() + " could not be parsed: " + e.getClass().getSimpleName());
        }
    }

    private void waitForTurn() {
        if (lastCallNanos != null) {
            Duration wait = properties.minInterval().minusNanos(System.nanoTime() - lastCallNanos);
            if (wait.compareTo(Duration.ZERO) > 0) {
                sleep(wait);
            }
        }
        lastCallNanos = System.nanoTime();
    }

    private void sleep(Duration duration) {
        try {
            sleeper.sleep(duration);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new FplClientException("Interrupted while waiting to call FPL");
        }
    }

    private record Reply(int status, byte[] body) {
    }
}
