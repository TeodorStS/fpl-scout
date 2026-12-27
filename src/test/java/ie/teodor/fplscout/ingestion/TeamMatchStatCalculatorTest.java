package ie.teodor.fplscout.ingestion;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import ie.teodor.fplscout.domain.PlayerMatchStat;
import ie.teodor.fplscout.domain.Season;
import ie.teodor.fplscout.domain.TeamMatchStat;
import ie.teodor.fplscout.fplclient.dto.BootstrapDto;
import ie.teodor.fplscout.fplclient.dto.FixtureDto;
import ie.teodor.fplscout.fplclient.dto.TeamDto;

/** Arsenal (code 3) beat Everton (code 11) 2-1. One Arsenal goal was an Everton own goal. */
class TeamMatchStatCalculatorTest {

    private static final int ARSENAL = 3;
    private static final int EVERTON = 11;
    private static final Instant KICKOFF = Instant.parse("2026-11-07T15:00:00Z");

    private final SeasonState state = new SeasonState(new RawCopies.Newest(Instant.parse("2026-11-12T09:00:00Z"),
            new Season("2026-27", Instant.parse("2026-08-21T17:30:00Z"), Season.Status.ACTIVE),
            new BootstrapDto(List.of(), List.of(new TeamDto(1, ARSENAL, "Arsenal", "ARS"),
                    new TeamDto(2, EVERTON, "Everton", "EVE")), List.of(), null),
            List.of(new FixtureDto(91, 910, 10, KICKOFF, true, true, 1, 2, 2, 1, 3, 3))), Set.of(), Set.of());

    private final List<PlayerMatchStat> rows = new ArrayList<>();

    @Test
    void addsUpXgAndCountsTheOwnGoalForTheOtherSide() {
        starters(ARSENAL, 1, 0);
        starters(EVERTON, 1, 1);

        assertThat(calculate()).containsExactly(
                new TeamMatchStat("2026-27", ARSENAL, 91, 10, KICKOFF, EVERTON, true, 2, 1, 1.1, 1.1, true),
                new TeamMatchStat("2026-27", EVERTON, 91, 10, KICKOFF, ARSENAL, false, 1, 2, 1.1, 1.1, true));
    }

    @Test
    void isIncompleteWhenAGoalIsMissing() {
        starters(ARSENAL, 1, 0);
        starters(EVERTON, 1, 0);

        assertThat(calculate()).hasSize(2).noneMatch(TeamMatchStat::complete);
    }

    @Test
    void isIncompleteWhenAStarterIsMissing() {
        starters(ARSENAL, 1, 0);
        starters(EVERTON, 1, 1);
        rows.remove(5);

        assertThat(calculate()).hasSize(2).noneMatch(TeamMatchStat::complete);
    }

    private List<TeamMatchStat> calculate() {
        return new TeamMatchStatCalculator().calculate(state, 10, rows);
    }

    /** Eleven starters with 0.1 xG each. The first one scores the goals and own goals. */
    private void starters(int team, int goals, int ownGoals) {
        for (int i = 0; i < 11; i++) {
            rows.add(new PlayerMatchStat("2026-27", team * 100 + i, 91, 10, KICKOFF, team,
                    team == ARSENAL ? EVERTON : ARSENAL, team == ARSENAL, 90, true, i == 0 ? goals : 0, 0, 0.1, 0, 0,
                    false, 0, i == 0 ? ownGoals : 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 2, null, null));
        }
    }
}
