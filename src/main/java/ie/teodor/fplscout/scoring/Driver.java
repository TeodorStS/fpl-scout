package ie.teodor.fplscout.scoring;

/** Why a player is worth a look. The website shows these as badges, so a code never changes its meaning. */
public enum Driver {
    MINUTES_SECURE,
    /** Many and good chances to score or assist, by xG and xA. */
    UNDERLYING_ATTACK,
    GOOD_FIXTURES,
    CLEAN_SHEETS,
    /** Projected to get more points than others of the same position and price. */
    GOOD_VALUE,
    /** First in the club's order for penalties. */
    PENALTY_TAKER
}
