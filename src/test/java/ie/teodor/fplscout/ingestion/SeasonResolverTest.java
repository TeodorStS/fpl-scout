package ie.teodor.fplscout.ingestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;

import ie.teodor.fplscout.domain.Season;
import ie.teodor.fplscout.fplclient.dto.BootstrapDto;
import ie.teodor.fplscout.fplclient.dto.EventDto;

class SeasonResolverTest {

    private final SeasonResolver resolver = new SeasonResolver();

    @Test
    void namesTheSeasonAfterTheGameweek1Deadline() {
        assertThat(resolver.resolve(bootstrapWithGameweek(1, "2026-08-21T17:30:00Z")).id()).isEqualTo("2026-27");
    }

    @Test
    void padsTheSecondYear() {
        assertThat(resolver.resolve(bootstrapWithGameweek(1, "2099-08-21T17:30:00Z")).id()).isEqualTo("2099-00");
    }

    @Test
    void failsLoudlyWithoutGameweek1() {
        assertThatThrownBy(() -> resolver.resolve(bootstrapWithGameweek(2, "2026-08-28T17:30:00Z")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void readsTheStatusFromTheGameweeks() {
        assertThat(statusOf(gameweek(1, false, false), gameweek(2, false, false))).isEqualTo(Season.Status.UPCOMING);
        assertThat(statusOf(gameweek(1, false, true), gameweek(2, false, false))).isEqualTo(Season.Status.ACTIVE);
        assertThat(statusOf(gameweek(1, true, false), gameweek(2, false, false))).isEqualTo(Season.Status.ACTIVE);
        assertThat(statusOf(gameweek(1, true, false), gameweek(2, true, true))).isEqualTo(Season.Status.FINISHED);
    }

    private Season.Status statusOf(EventDto... events) {
        return resolver.resolve(new BootstrapDto(List.of(events), List.of(), List.of(), null)).status();
    }

    private static EventDto gameweek(int id, boolean finished, boolean current) {
        return new EventDto(id, "Gameweek " + id, Instant.parse("2026-08-21T17:30:00Z"), finished, finished, false,
                current, false);
    }

    private static BootstrapDto bootstrapWithGameweek(int id, String deadline) {
        EventDto event = new EventDto(id, "Gameweek " + id, Instant.parse(deadline), false, false, false, false, true);
        return new BootstrapDto(List.of(event), List.of(), List.of(), null);
    }
}
