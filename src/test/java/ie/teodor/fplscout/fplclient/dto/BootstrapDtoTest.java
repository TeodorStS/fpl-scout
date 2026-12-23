package ie.teodor.fplscout.fplclient.dto;

import static ie.teodor.fplscout.TestData.savedResponse;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

class BootstrapDtoTest {

    private final JsonMapper strict =
            JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();

    private final BootstrapDto bootstrap =
            strict.readValue(savedResponse("bootstrap-static.json"), BootstrapDto.class);

    @Test
    void parsesTheSavedResponse() {
        assertThat(bootstrap.events()).hasSize(38);
        assertThat(bootstrap.teams()).hasSize(20);
        assertThat(bootstrap.elements()).extracting(ElementDto::webName)
                .containsExactly("Raya", "Gabriel", "Saka", "Cherki", "Haaland");
    }

    @Test
    void parsesATeam() {
        assertThat(bootstrap.teams().get(0)).isEqualTo(new TeamDto(1, 3, "Arsenal", "ARS"));
    }

    @Test
    void parsesAGameweek() {
        assertThat(bootstrap.events().get(0)).isEqualTo(new EventDto(1, "Gameweek 1",
                Instant.parse("2026-08-21T17:30:00Z"), true, true, false, false, false));
    }

    @Test
    void readsThePreviousCurrentAndNextFlags() {
        assertThat(bootstrap.events()).filteredOn(EventDto::isPrevious).extracting(EventDto::id).containsExactly(9);
        assertThat(bootstrap.events()).filteredOn(EventDto::isCurrent).extracting(EventDto::id).containsExactly(10);
        assertThat(bootstrap.events()).filteredOn(EventDto::isNext).extracting(EventDto::id).containsExactly(11);
    }

    @Test
    void keepsTheChanceOfPlayingOfAnInjuredPlayer() {
        ElementDto saka = bootstrap.elements().get(2);

        assertThat(saka.status()).isEqualTo("i");
        assertThat(saka.chanceOfPlayingNextRound()).isZero();
    }

    @Test
    void ignoresUnknownFieldsAtEveryLevel() {
        String json = """
                {"brand_new_field":1,
                 "events":[{"id":1,"finished":false,"data_checked":false,"is_previous":false,"is_current":false,
                            "is_next":true,"brand_new_field":1}],
                 "teams":[{"id":1,"code":3,"brand_new_field":1}],
                 "elements":[]}
                """;

        BootstrapDto parsed = strict.readValue(json, BootstrapDto.class);

        assertThat(parsed.events().get(0).isNext()).isTrue();
        assertThat(parsed.teams().get(0).code()).isEqualTo(3);
    }
}
