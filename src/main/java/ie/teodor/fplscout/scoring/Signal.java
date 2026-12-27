package ie.teodor.fplscout.scoring;

import java.util.OptionalDouble;

/** One number about a player that can be compared with others in the same position. */
public interface Signal {

    String name();

    /** Empty means there is too little data. It never means zero. */
    OptionalDouble compute(PlayerProjection player);
}
