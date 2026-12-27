package ie.teodor.fplscout.scoring;

/**
 * One part of the picture behind a score.
 *
 * @param percentile how many percent of the likely starters in the same position the player is ahead of
 */
public record Component(double value, double percentile) {
}
