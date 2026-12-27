package ie.teodor.fplscout.ingestion;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Reports to Healthchecks.io, which sends an email when a report says "failed" or when none arrives.
 * Reporting never throws, so a problem with it cannot stop a job.
 */
@Component
public class AlertClient {

    private static final Logger log = LoggerFactory.getLogger(AlertClient.class);

    private static final Duration TIMEOUT = Duration.ofSeconds(10);

    /** Secret: whoever knows it can report in our name, so it is never logged. */
    private final String url;
    private final RestClient http;

    public AlertClient(@Value("${fplscout.alert.url}") String url) {
        this.url = url.strip().replaceAll("/+$", "");
        JdkClientHttpRequestFactory requestFactory =
                new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(TIMEOUT).build());
        requestFactory.setReadTimeout(TIMEOUT);
        this.http = RestClient.builder().requestFactory(requestFactory).build();
    }

    public void ok() {
        send("", "");
    }

    /** @param problem a fixed sentence, without FPL's data */
    public void fail(String problem) {
        log.error("Alert: {}", problem);
        send("/fail", problem);
    }

    private void send(String path, String body) {
        if (url.isEmpty()) {
            return;
        }
        try {
            http.post().uri(URI.create(url + path)).body(body).retrieve().toBodilessEntity();
        } catch (RuntimeException e) {
            // The type only, because the message contains the address.
            log.warn("The alert service could not be reached: {}", e.getClass().getSimpleName());
        }
    }
}
