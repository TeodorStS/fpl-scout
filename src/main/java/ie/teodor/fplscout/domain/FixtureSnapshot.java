package ie.teodor.fplscout.domain;

import java.time.Instant;
import java.util.List;

/** The matches still to be played, as the fixture list stood just before a deadline. */
public record FixtureSnapshot(String season, int gameweek, Instant deadline, Instant capturedAt,
        SnapshotSource source, List<PlannedMatch> matches) {

    /** @param gameweek null while the match is postponed, and so is {@code kickoff} */
    public record PlannedMatch(int fixtureId, Integer gameweek, Instant kickoff, int homeTeamCode, int awayTeamCode) {
    }
}
