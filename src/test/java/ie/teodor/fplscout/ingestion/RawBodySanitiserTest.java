package ie.teodor.fplscout.ingestion;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import ie.teodor.fplscout.ingestion.RawBodySanitiser.UnusableBodyException;

class RawBodySanitiserTest {

    private final RawBodySanitiser sanitiser = new RawBodySanitiser();

    @Test
    void removesBannedFieldsAtAnyDepthAndKeepsTheRestUnchanged() {
        String body = """
                {"news":"top","elements":[{"id":1,"news":"Knee injury","news_added":"2026-11-01","photo":"1.jpg","birth_date":"1999-01-01","region":73,"team_join_date":"2025-06-10",\
                "scout_news_link":"x","scout_risks":[{"notes":"x"}],"web_name":"Tóth","ep":1.10,"rate":0.0,"form":null}]}""";

        assertThat(sanitise(body)).isEqualTo(
                "{\"elements\":[{\"id\":1,\"web_name\":\"Tóth\",\"ep\":1.10,\"rate\":0.0,\"form\":null}]}");
    }

    @Test
    void handlesABodyThatIsAnArray() {
        assertThat(sanitise("[{\"id\":1,\"news\":\"x\"}]")).isEqualTo("[{\"id\":1}]");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "<html>Knee injury</html>", "Knee injury", "\"Knee injury\"", "{\"news\":\"Knee inj",
            "{} Knee injury"})
    void rejectsAnythingElseWithoutQuotingIt(String body) {
        assertThatThrownBy(() -> sanitise(body))
                .isInstanceOf(UnusableBodyException.class)
                .hasNoCause()
                .hasMessageNotContaining("Knee");
    }

    private String sanitise(String body) {
        return new String(sanitiser.sanitise(body.getBytes(UTF_8)), UTF_8);
    }
}
