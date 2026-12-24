package ie.teodor.fplscout.domain;

/** A player in one season. {@code code} is the same every season; {@code fplId} is not. */
public record Player(String season, int code, int fplId, String webName, int teamCode, Position position) {
}
