package ie.teodor.fplscout.scoring;

/** What speaks against a player, or should be known first. A code never changes its meaning. */
public enum Warning {
    /** May miss the next match. */
    DOUBTFUL,
    INJURED,
    SUSPENDED,
    /** Has left the club or can't be used for another reason. */
    UNAVAILABLE,
    /** The club has no match in the coming gameweek. */
    NO_MATCH_THIS_GAMEWEEK,
    /** The price went up since the last deadline. */
    PRICE_ROSE,
    PRICE_FELL;

    /** Whether the player may not be able to play. */
    public boolean isAboutFitness() {
        return this == DOUBTFUL || this == INJURED || this == SUSPENDED || this == UNAVAILABLE;
    }
}
