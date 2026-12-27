package ie.teodor.fplscout.scoring;

import java.util.List;

/** @param drivers the strongest first; empty when nothing stands out */
public record Reason(String summary, List<Driver> drivers, List<Warning> warnings) {
}
