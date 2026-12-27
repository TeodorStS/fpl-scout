package ie.teodor.fplscout.domain;

import java.util.List;

/** Everything known just before one deadline. */
public record GameweekSnapshot(FixtureSnapshot fixtures, List<PlayerSnapshot> players) {
}
