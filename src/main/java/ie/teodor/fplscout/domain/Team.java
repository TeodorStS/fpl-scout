package ie.teodor.fplscout.domain;

/** A club in one season. {@code code} is the same every season; {@code fplId} is not. */
public record Team(String season, int code, int fplId, String name, String shortName) {
}
