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
}
