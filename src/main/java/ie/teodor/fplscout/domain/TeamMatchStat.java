package ie.teodor.fplscout.domain;

import java.time.Instant;

/**
 * One club's side of one finished match. Goals are the real score; xG is the sum of the players' xG.
 *
 * @param complete false when a player's row may be missing on either side, so the xG may be too low
 */
public record TeamMatchStat(
        String season,
        int teamCode,
        int fixtureId,
        int gameweek,
        Instant kickoff,
        int opponentCode,
        boolean wasHome,
        int goalsFor,
        int goalsAgainst,
        double xGFor,
        double xGAgainst,
        boolean complete
) {
}
