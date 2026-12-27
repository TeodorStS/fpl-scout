package ie.teodor.fplscout.scoring;

/**
 * A straight line from the projected points to the points that players of one position really got.
 *
 * @param base  added for a player who certainly plays, less for the others, so nobody gets points on the bench
 * @param slope below 1 when high projections were too high
 */
public record Correction(double base, double slope) {

    double apply(double plays, double points) {
        return base * plays + slope * points;
    }
}
