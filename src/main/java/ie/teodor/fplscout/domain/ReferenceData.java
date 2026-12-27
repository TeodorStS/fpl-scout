package ie.teodor.fplscout.domain;

import java.util.List;

/** Everything one sync writes, all from the same season. */
public record ReferenceData(Season season, List<Gameweek> gameweeks, List<Team> teams, List<Player> players,
        List<Fixture> fixtures) {
}
