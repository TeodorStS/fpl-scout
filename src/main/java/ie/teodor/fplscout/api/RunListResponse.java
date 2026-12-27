package ie.teodor.fplscout.api;

import java.time.Instant;
import java.util.List;

/** The final lists that count, newest first. */
public record RunListResponse(String season, List<Run> runs, String source, String disclaimer) {

    public record Run(int gameweek, String modelVersion, Instant deadline, Instant generatedAt) {
    }
}
