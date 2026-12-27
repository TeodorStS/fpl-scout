package ie.teodor.fplscout.fplclient;

import static ie.teodor.fplscout.TestData.savedResponse;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpServer;

import tools.jackson.databind.json.JsonMapper;

/** Runs the real client against a small local web server. Waits are recorded, not slept. */
class HttpFplClientTest {

    private static final byte[] BOOTSTRAP = savedResponse("bootstrap-static.json");

    private final Deque<Integer> statuses = new ArrayDeque<>();
    private final List<String> paths = Collections.synchronizedList(new ArrayList<>());
    private final List<String> userAgents = new ArrayList<>();
    private final List<Duration> waits = new ArrayList<>();
    private byte[] body = BOOTSTRAP;
    private HttpServer server;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            paths.add(exchange.getRequestURI().getPath());
            userAgents.add(exchange.getRequestHeaders().getFirst("User-Agent"));
            int status = statuses.isEmpty() ? 200 : statuses.poll();
            byte[] reply = status == 200 ? body : "busy".getBytes();
            exchange.sendResponseHeaders(status, reply.length);
            exchange.getResponseBody().write(reply);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void a503ThenA200IsOneSuccessfulFetch() {
        statuses.add(503);

        assertThat(client(Duration.ZERO).fetchBootstrap().teams()).hasSize(20);

        assertThat(paths).containsExactly("/bootstrap-static/", "/bootstrap-static/");
        assertThat(waits).containsExactly(Duration.ofSeconds(2));
    }

    @Test
    void givesUpAfterFourAttemptsWithGrowingWaits() {
        statuses.addAll(List.of(429, 500, 502, 503, 200));

        assertThatThrownBy(() -> client(Duration.ZERO).fetchRaw(FplEndpoint.BOOTSTRAP))
                .isInstanceOf(FplClientException.class)
                .hasMessage("bootstrap-static failed after 4 attempts: HTTP 503");

        assertThat(paths).hasSize(4);
        assertThat(waits).containsExactly(Duration.ofSeconds(2), Duration.ofSeconds(4), Duration.ofSeconds(8));
    }

    @Test
    void doesNotRetryAClientError() {
        statuses.add(404);

        assertThatThrownBy(() -> client(Duration.ZERO).fetchFixtures())
                .isInstanceOf(FplClientException.class)
                .hasMessage("fixtures failed: HTTP 404");

        assertThat(paths).containsExactly("/fixtures/");
    }

    @Test
    void retriesWhenTheServerCannotBeReached() {
        server.stop(0);

        assertThatThrownBy(() -> client(Duration.ZERO).fetchFixtures())
                .isInstanceOf(FplClientException.class)
                .hasMessageStartingWith("fixtures failed after 4 attempts: network error");
    }

    @Test
    void leavesAboutASecondBetweenCalls() {
        body = savedResponse("fixtures.json");
        // One minute instead of one second, so a slow machine cannot make this test flaky.
        HttpFplClient client = client(Duration.ofMinutes(1));

        client.fetchFixtures();
        assertThat(waits).isEmpty();

        client.fetchFixtures();
        assertThat(waits).singleElement().satisfies(wait ->
                assertThat(wait).isBetween(Duration.ofSeconds(30), Duration.ofMinutes(1)));
    }

    @Test
    void readsOnePlayersMatches() {
        body = savedResponse("element-summary-1.json");

        assertThat(client(Duration.ZERO).fetchElementSummary(1).history()).hasSize(10);

        assertThat(paths).containsExactly("/element-summary/1/");
    }

    @Test
    void readsAGameweek() {
        body = savedResponse("event-live-10.json");

        assertThat(client(Duration.ZERO).fetchRawGameweekLive(10)).isEqualTo(body);

        assertThat(paths).containsExactly("/event/10/live/");
    }

    @Test
    void anotherCallerGetsItsTurnDuringALongLoad() throws Exception {
        HttpFplClient client = client(Duration.ZERO);
        AtomicBoolean stop = new AtomicBoolean();
        Thread longLoad = new Thread(() -> {
            while (!stop.get()) {
                client.fetchRawGameweekLive(1);
            }
        });
        longLoad.start();
        try {
            while (paths.size() < 5) {
                Thread.onSpinWait();
            }
            int before = paths.size();

            client.fetchRaw(FplEndpoint.FIXTURES);

            // Room for calls made before this one joined the queue. An unfair lock would allow hundreds.
            assertThat(paths.indexOf("/fixtures/") - before).isLessThan(20);
        } finally {
            stop.set(true);
            longLoad.join();
        }
    }

    @Test
    void saysWhoIsCalling() {
        client(Duration.ZERO).fetchBootstrap();

        assertThat(userAgents).singleElement().asString().contains("FPL-Scout", "contact: someone@example.com");
    }

    @Test
    void refusesToCallWithoutAContactEmail() {
        HttpFplClient client = client(Duration.ZERO, " ");

        assertThatThrownBy(client::fetchBootstrap)
                .isInstanceOf(FplClientException.class)
                .hasMessageContaining("FPL_CONTACT_EMAIL");

        assertThat(paths).isEmpty();
    }

    @Test
    void aParsingErrorDoesNotQuoteTheBody() {
        body = "Knee injury".getBytes();

        assertThatThrownBy(() -> client(Duration.ZERO).fetchBootstrap())
                .isInstanceOf(FplClientException.class)
                .hasNoCause()
                .hasMessageNotContaining("Knee");
    }

    private HttpFplClient client(Duration minInterval) {
        return client(minInterval, "someone@example.com");
    }

    private HttpFplClient client(Duration minInterval, String contactEmail) {
        FplClientProperties properties = new FplClientProperties(
                "http://localhost:" + server.getAddress().getPort(), contactEmail, minInterval, 4,
                Duration.ofSeconds(2), Duration.ofSeconds(5), Duration.ofSeconds(5));
        return new HttpFplClient(properties, JsonMapper.builder().build(), waits::add);
    }
}
