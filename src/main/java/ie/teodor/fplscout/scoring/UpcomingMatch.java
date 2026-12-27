package ie.teodor.fplscout.scoring;

import java.time.Instant;

/** A match to be played, seen from one club. */
public record UpcomingMatch(int fixtureId, int gameweek, Instant kickoff, int opponentCode, boolean home) {
}
