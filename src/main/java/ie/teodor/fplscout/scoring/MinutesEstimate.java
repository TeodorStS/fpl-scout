package ie.teodor.fplscout.scoring;

/**
 * What to expect of a player's minutes in one match.
 *
 * @param starts     the chance of starting
 * @param plays      the chance of playing at all
 * @param reaches60  the chance of playing 60 minutes or more
 * @param minutes    expected minutes
 */
public record MinutesEstimate(double starts, double plays, double reaches60, double minutes) {

    static final MinutesEstimate NONE = new MinutesEstimate(0, 0, 0, 0);

    /** Expected minutes if the player plays. */
    double minutesWhenPlaying() {
        return plays == 0 ? 0 : minutes / plays;
    }

    /** All chances and the minutes, times the chance of being fit. */
    MinutesEstimate times(double availability) {
        return new MinutesEstimate(starts * availability, plays * availability, reaches60 * availability,
                minutes * availability);
    }
}
