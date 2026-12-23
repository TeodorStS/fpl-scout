package ie.teodor.fplscout.fplclient.dto;

import static ie.teodor.fplscout.TestData.savedResponse;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

class FixtureDtoTest {

    private final JsonMapper strict =
            JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();

    private final List<FixtureDto> fixtures =
            strict.readValue(savedResponse("fixtures.json"), new TypeReference<>() { });

    @Test
    void parsesAFinishedMatch() {
        assertThat(fixtures).hasSize(380);
        assertThat(fixtures.get(0)).isEqualTo(new FixtureDto(1, 2645195, 1, Instant.parse("2026-08-21T19:00:00Z"),
                true, true, 1, 7, 3, 0, fixtures.get(0).homeDifficulty(), fixtures.get(0).awayDifficulty()));
    }

    @Test
    void parsesAMatchThatHasNotStarted() {
        assertThat(fixtures.get(379)).isEqualTo(new FixtureDto(380, 2645574, 38, Instant.parse("2027-05-30T15:00:00Z"),
                false, false, 20, 15, null, null, 4, 3));
    }

    @Test
    void parsesAPostponedMatchAndIgnoresUnknownFields() {
        String json = """
                {"id":5,"code":50,"event":null,"kickoff_time":null,"finished":false,"finished_provisional":false,
                 "team_h":1,"team_a":2,"team_h_score":null,"team_a_score":null,
                 "team_h_difficulty":3,"team_a_difficulty":2,"brand_new_field":"surprise"}
                """;

        FixtureDto postponed = strict.readValue(json, FixtureDto.class);

        assertThat(postponed).isEqualTo(
                new FixtureDto(5, 50, null, null, false, false, 1, 2, null, null, 3, 2));
    }
}
