package ie.teodor.fplscout.scoring;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import ie.teodor.fplscout.domain.FixtureSnapshot;
import ie.teodor.fplscout.domain.PlayerMatchStat;
import ie.teodor.fplscout.domain.PlayerSnapshot;
import ie.teodor.fplscout.domain.ScoringRules;
import ie.teodor.fplscout.domain.TeamMatchStat;

/**
 * A view over data that is already loaded. It may be given a whole season: it drops everything from after
 * the deadline itself, so that whoever loads the data cannot get this wrong.
 */
public class InMemoryGameweekView implements GameweekView {

    /** Kickoff to the final whistle, with half-time and stoppages. */
    private static final Duration MATCH_LENGTH = Duration.ofMinutes(150);

    private final FixtureSnapshot fixtures;
    private final ScoringRules rules;
    private final List<PlayerSnapshot> players;
    private final Map<Integer, List<PlayerSnapshot>> earlierSnapshots;
    private final Map<Integer, List<PlayerMatchStat>> matches;
    private final List<TeamMatchStat> teamMatches;

    /** @param fixtures the fixture list just before the deadline; it also decides which deadline that is */
    public InMemoryGameweekView(FixtureSnapshot fixtures, ScoringRules rules, List<PlayerSnapshot> snapshots,
            List<PlayerMatchStat> playerMatches, List<TeamMatchStat> teamMatches) {
        this.fixtures = fixtures;
        this.rules = rules;
        this.players = snapshots.stream().filter(snapshot -> snapshot.season().equals(fixtures.season())
                && snapshot.gameweek() == fixtures.gameweek()).toList();
        this.earlierSnapshots = snapshots.stream().filter(snapshot -> snapshot.deadline().isBefore(asOf()))
                .collect(Collectors.groupingBy(PlayerSnapshot::playerCode));
        this.matches = playerMatches.stream().filter(match -> isOver(match.kickoff()))
                .sorted(Comparator.comparing(PlayerMatchStat::kickoff).reversed())
                .collect(Collectors.groupingBy(PlayerMatchStat::playerCode));
        this.teamMatches = teamMatches.stream().filter(match -> isOver(match.kickoff())).toList();
    }

    @Override
    public String season() {
        return fixtures.season();
    }

    @Override
    public int gameweek() {
        return fixtures.gameweek();
    }

    @Override
    public final Instant asOf() {
        return fixtures.deadline();
    }

    @Override
    public ScoringRules rules() {
        return rules;
    }

    @Override
    public List<PlayerSnapshot> players() {
        return players;
    }

    @Override
    public List<PlayerSnapshot> earlierSnapshotsOf(int playerCode) {
        return earlierSnapshots.getOrDefault(playerCode, List.of());
    }

    @Override
    public List<PlayerMatchStat> matchesOf(int playerCode) {
        return matches.getOrDefault(playerCode, List.of());
    }

    @Override
    public List<TeamMatchStat> teamMatches() {
        return teamMatches;
    }

    @Override
    public List<UpcomingMatch> upcomingMatches(int teamCode, int count) {
        return fixtures.matches().stream()
                .filter(match -> match.gameweek() != null && match.kickoff() != null
                        && match.kickoff().isAfter(asOf()))
                .filter(match -> match.homeTeamCode() == teamCode || match.awayTeamCode() == teamCode)
                .map(match -> new UpcomingMatch(match.fixtureId(), match.gameweek(), match.kickoff(),
                        match.homeTeamCode() == teamCode ? match.awayTeamCode() : match.homeTeamCode(),
                        match.homeTeamCode() == teamCode))
                .sorted(Comparator.comparing(UpcomingMatch::kickoff))
                .limit(count).toList();
    }

    /** A match still being played at the deadline is not over: its result was not known yet. */
    private boolean isOver(Instant kickoff) {
        return !kickoff.plus(MATCH_LENGTH).isAfter(asOf());
    }
}
