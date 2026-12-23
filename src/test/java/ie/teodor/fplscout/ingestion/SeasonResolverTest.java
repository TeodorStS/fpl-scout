package ie.teodor.fplscout.ingestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;

import ie.teodor.fplscout.fplclient.dto.BootstrapDto;
import ie.teodor.fplscout.fplclient.dto.EventDto;

class SeasonResolverTest {

    private final SeasonResolver resolver = new SeasonResolver();

    @Test
    void namesTheSeasonAfterTheGameweek1Deadline() {
        assertThat(resolver.resolve(bootstrapWithGameweek(1, "2026-08-21T17:30:00Z"))).isEqualTo("2026-27");
    }

    @Test
    void padsTheSecondYear() {
        assertThat(resolver.resolve(bootstrapWithGameweek(1, "2099-08-21T17:30:00Z"))).isEqualTo("2099-00");
    }

    @Test
    void failsLoudlyWithoutGameweek1() {
        assertThatThrownBy(() -> resolver.resolve(bootstrapWithGameweek(2, "2026-08-28T17:30:00Z")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static BootstrapDto bootstrapWithGameweek(int id, String deadline) {
        EventDto event = new EventDto(id, "Gameweek " + id, Instant.parse(deadline), false, false, false, false, true);
        return new BootstrapDto(List.of(event), List.of(), List.of());
    }
}
