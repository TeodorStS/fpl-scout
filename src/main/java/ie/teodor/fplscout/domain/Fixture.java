package ie.teodor.fplscout.domain;

import java.time.Instant;

/**
 * One match. {@code gameweek} and {@code kickoff} are null while it is postponed, and the scores are
 * null until it starts.
 */
public record Fixture(
        String season,
        int fplId,
        Integer gameweek,
        Instant kickoff,
        int homeTeamCode,
        int awayTeamCode,
        int homeDifficulty,
        int awayDifficulty,
        boolean finished,
        Integer homeScore,
        Integer awayScore
) {
}
