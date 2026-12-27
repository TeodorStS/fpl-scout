package ie.teodor.fplscout.backtest;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.stream.Collectors;

import ie.teodor.fplscout.domain.Fixture;
import ie.teodor.fplscout.domain.PlayerMatchStat;
import ie.teodor.fplscout.domain.PlayerSnapshot;
import ie.teodor.fplscout.domain.Position;
import ie.teodor.fplscout.domain.ScoringRules;
import ie.teodor.fplscout.domain.SnapshotSource;
import ie.teodor.fplscout.domain.TeamMatchStat;

/**
 * One finished season. A match without player rows is only in the fixture list.
 *
 * @param snapshots the players as they were at each gameweek's deadline
 */
public record ArchiveSeason(String id, ScoringRules rules, List<Fixture> fixtures,
        SortedMap<Integer, List<PlayerSnapshot>> snapshots, List<PlayerMatchStat> playerMatches,
        List<TeamMatchStat> teamMatches) {

    /** FPL closes a gameweek this long before its first match. */
    private static final Duration DEADLINE_BEFORE_KICKOFF = Duration.ofMinutes(90);

    /** Everybody owns 15 players, so the number of managers follows from the number of players owned. */
    private static final int SQUAD_SIZE = 15;

    /** @param clubsWithGaps clubs of which a player was left out, so their xG is too low */
    static ArchiveSeason of(String id, List<Fixture> fixtures, List<PlayerMatchStat> playerMatches,
            Map<Integer, Position> positions, Map<MatchKey, Transfers> transfers, Set<Integer> clubsWithGaps) {
        Map<Integer, List<PlayerMatchStat>> byFixture =
                playerMatches.stream().collect(Collectors.groupingBy(PlayerMatchStat::fixtureId));
        List<TeamMatchStat> teamMatches = fixtures.stream().filter(match -> byFixture.containsKey(match.fplId()))
                .flatMap(match -> TeamMatchStat.bothSides(match,
                byFixture.getOrDefault(match.fplId(), List.of()), !clubsWithGaps.contains(match.homeTeamCode())
                        && !clubsWithGaps.contains(match.awayTeamCode())).stream()).toList();
        return new ArchiveSeason(id, SeasonRules.of(id), fixtures,
                snapshots(id, fixtures, playerMatches, positions, transfers), playerMatches, teamMatches);
    }

    record MatchKey(int playerCode, int fixtureId) {
    }

    record Transfers(int in, int out) {

        private static final Transfers UNKNOWN = new Transfers(0, 0);
    }

    public Instant deadline(int gameweek) {
        return deadlines(fixtures).get(gameweek);
    }

    private static SortedMap<Integer, Instant> deadlines(List<Fixture> fixtures) {
        SortedMap<Integer, Instant> deadlines = new TreeMap<>();
        fixtures.forEach(match -> deadlines.merge(match.gameweek(), match.kickoff().minus(DEADLINE_BEFORE_KICKOFF),
                (one, other) -> one.isBefore(other) ? one : other));
        return deadlines;
    }

    private static SortedMap<Integer, List<PlayerSnapshot>> snapshots(String season, List<Fixture> fixtures,
            List<PlayerMatchStat> playerMatches, Map<Integer, Position> positions,
            Map<MatchKey, Transfers> transfers) {
        Map<Integer, List<PlayerMatchStat>> byGameweek =
                playerMatches.stream().collect(Collectors.groupingBy(PlayerMatchStat::gameweek));
        Map<Integer, Integer> lastGameweekOfClub = new HashMap<>();
        Map<Integer, PlayerMatchStat> newest = new TreeMap<>();
        SortedMap<Integer, List<PlayerSnapshot>> snapshots = new TreeMap<>();
        deadlines(fixtures).forEach((gameweek, deadline) -> {
            Map<Integer, PlayerMatchStat> now = new TreeMap<>();
            // A club without a match has no rows this week, so its players are as they were in its last one.
            newest.forEach((code, row) -> {
                if (row.gameweek() == lastGameweekOfClub.get(row.teamCode()) && fixtures.stream().noneMatch(match ->
                        match.gameweek().equals(gameweek) && (match.homeTeamCode() == row.teamCode()
                                || match.awayTeamCode() == row.teamCode()))) {
                    now.put(code, row);
                }
            });
            byGameweek.getOrDefault(gameweek, List.of()).stream()
                    .sorted(Comparator.comparing(PlayerMatchStat::kickoff).reversed())
                    .forEach(row -> now.put(row.playerCode(), row)); // The first match of a double gameweek wins.

            double managers = now.values().stream().mapToDouble(PlayerMatchStat::selectedBy).sum() / SQUAD_SIZE;
            List<PlayerSnapshot> players = new ArrayList<>();
            now.forEach((code, row) -> {
                Transfers moved = row.gameweek() == gameweek
                        ? transfers.getOrDefault(new MatchKey(code, row.fixtureId()), Transfers.UNKNOWN)
                        : Transfers.UNKNOWN;
                players.add(new PlayerSnapshot(season, gameweek, deadline, deadline, SnapshotSource.DAILY, code,
                        row.teamCode(), positions.get(code), row.priceTenths(),
                        managers == 0 ? 0 : 100 * row.selectedBy() / managers, "a", null, null, moved.in(),
                        moved.out(), 0, null, null, null, null, 1));
            });
            snapshots.put(gameweek, List.copyOf(players));
            newest.putAll(now);
            now.values().stream().filter(row -> row.gameweek() == gameweek)
                    .forEach(row -> lastGameweekOfClub.put(row.teamCode(), gameweek));
        });
        return snapshots;
    }
}
