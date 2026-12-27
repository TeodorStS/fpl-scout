package ie.teodor.fplscout.scoring;

import java.time.Instant;
import java.util.List;

import ie.teodor.fplscout.domain.PlayerMatchStat;
import ie.teodor.fplscout.domain.PlayerSnapshot;
import ie.teodor.fplscout.domain.ScoringRules;
import ie.teodor.fplscout.domain.TeamMatchStat;

/**
 * Everything that was known just before one deadline. It is the model's only source of data, and nothing
 * from after the deadline may come through it.
 */
public interface GameweekView {

    String season();

    /** The gameweek about to be played. */
    int gameweek();

    /** The deadline. */
    Instant asOf();

    ScoringRules rules();

    /** Every player in the game, with the price, ownership and status of that moment. */
    List<PlayerSnapshot> players();

    /** One player's snapshots from earlier gameweeks. */
    List<PlayerSnapshot> earlierSnapshotsOf(int playerCode);

    /** One player's matches, newest first. A match of the player's club without any minutes counts too. */
    List<PlayerMatchStat> matchesOf(int playerCode);

    /** Every club's matches. */
    List<TeamMatchStat> teamMatches();

    /** A club's next matches, soonest first. Postponed matches without a new date are left out. */
    List<UpcomingMatch> upcomingMatches(int teamCode, int count);
}
