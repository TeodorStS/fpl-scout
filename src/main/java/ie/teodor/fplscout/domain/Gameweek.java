package ie.teodor.fplscout.domain;

import java.time.Instant;

/** @param dataChecked true once FPL has checked the results, so the points are final */
public record Gameweek(String season, int number, Instant deadline, boolean finished, boolean dataChecked) {
}
