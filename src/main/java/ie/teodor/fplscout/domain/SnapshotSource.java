package ie.teodor.fplscout.domain;

/** How fresh the information in a snapshot was. */
public enum SnapshotSource {
    /** Fetched in the last hour before the deadline. */
    DEADLINE,
    /** From an earlier daily copy, because the capture before the deadline failed or did not exist yet. */
    DAILY
}
