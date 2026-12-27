package ie.teodor.fplscout.domain;

import java.time.Instant;

/** @param id for example "2026-27" */
public record Season(String id, Instant gw1Deadline, Status status) {

    public enum Status {
        /** The gameweek 1 deadline has not passed yet. */
        UPCOMING,
        ACTIVE,
        /** Every gameweek is finished. */
        FINISHED
    }

    /** The id of the season before: "2025-26" for "2026-27". */
    public static String before(String id) {
        int year = Integer.parseInt(id.substring(0, 4)) - 1;
        return "%d-%02d".formatted(year, (year + 1) % 100);
    }
}
