package ie.teodor.fplscout.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** The final lists that count, newest first. */
public record RunListResponse(String season, List<Run> runs, String source, String disclaimer) {

    /** The last three values mean the same as in {@link RunResponse}. */
    public record Run(int gameweek, String modelVersion, Instant deadline, Instant generatedAt, boolean complete,
            BigDecimal averageProjectedPoints, BigDecimal averagePoints) {
    }
}
