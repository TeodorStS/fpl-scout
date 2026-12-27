package ie.teodor.fplscout.ingestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import com.sun.net.httpserver.HttpServer;

@ExtendWith(OutputCaptureExtension.class)
class AlertClientTest {

    private final List<String> requests = Collections.synchronizedList(new ArrayList<>());
    private HttpServer server;
    private int status = 200;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            requests.add(exchange.getRequestURI().getPath() + " "
                    + new String(exchange.getRequestBody().readAllBytes()));
            exchange.sendResponseHeaders(status, -1);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void reportsSuccessAndFailure() {
        AlertClient alerts = new AlertClient(url() + "/");

        alerts.ok();
        alerts.fail("A gameweek has no snapshot");

        assertThat(requests).containsExactly("/secret-id ", "/secret-id/fail A gameweek has no snapshot");
    }

    @Test
    void aBrokenServiceOrAddressNeverThrowsAndTheAddressIsNeverLogged(CapturedOutput output) {
        status = 500;
        assertThatCode(() -> new AlertClient(url()).ok()).doesNotThrowAnyException();
        assertThatCode(() -> new AlertClient("http://localhost:1/secret-id").ok()).doesNotThrowAnyException();
        assertThatCode(() -> new AlertClient("not a url secret-id").ok()).doesNotThrowAnyException();

        assertThat(output).contains("The alert service could not be reached").doesNotContain("secret-id");
    }

    @Test
    void withoutAnAddressAProblemIsOnlyLogged(CapturedOutput output) {
        new AlertClient("").fail("A gameweek has no snapshot");

        assertThat(output).contains("Alert: A gameweek has no snapshot");
        assertThat(requests).isEmpty();
    }

    private String url() {
        return "http://localhost:" + server.getAddress().getPort() + "/secret-id";
    }
}
