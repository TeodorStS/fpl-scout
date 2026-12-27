package ie.teodor.fplscout.backtest;

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import ie.teodor.fplscout.backtest.ArchiveSeason.MatchKey;
import ie.teodor.fplscout.backtest.ArchiveSeason.Transfers;
import ie.teodor.fplscout.backtest.CsvTable.Row;
import ie.teodor.fplscout.domain.Fixture;
import ie.teodor.fplscout.domain.PlayerMatchStat;
import ie.teodor.fplscout.domain.Position;

/**
 * Reads seasons of the community archive github.com/vaastav/Fantasy-Premier-League from a local folder. It
 * turns the ids, which FPL gives out again every season, into the codes that stay the same.
 *
 * <p>The archive's xP column is never read. It was saved after the matches and may know their results.
 */
public class ArchiveReader {

    private static final Map<String, Position> POSITIONS = Map.of("GK", Position.GKP, "GKP", Position.GKP,
            "DEF", Position.DEF, "MID", Position.MID, "FWD", Position.FWD);
    /** Managers could be picked in 2024/25. They are not players. */
    private static final String MANAGER = "AM";

    private static final List<String> MATCH_COLUMNS = List.of("position", "element", "fixture", "GW", "was_home",
            "minutes", "starts", "goals_scored", "assists", "expected_goals", "expected_assists",
            "expected_goals_conceded", "clean_sheets", "goals_conceded", "own_goals", "penalties_saved",
            "penalties_missed", "yellow_cards", "red_cards", "saves", "bonus", "bps", "influence", "creativity",
            "threat", "total_points", "value", "selected", "transfers_in", "transfers_out");
    /** Published since 2025/26. */
    private static final List<String> DEFENSIVE_COLUMNS = List.of("clearances_blocks_interceptions", "recoveries",
            "tackles", "defensive_contribution");

    private final Path data;
    private final Set<Integer> suppressed;

    /**
     * @param archive    the folder of the archive, which has a folder {@code data} in it
     * @param suppressed codes of players who must not be used
     */
    public ArchiveReader(Path archive, Set<Integer> suppressed) {
        this.data = archive.resolve("data");
        this.suppressed = suppressed;
    }

    /** @param season for example "2024-25" */
    public ArchiveSeason read(String season) {
        Path folder = data.resolve(season);
        Map<Integer, Integer> teamCodes = codes(folder.resolve("teams.csv"));
        Map<Integer, Integer> playerCodes = codes(folder.resolve("players_raw.csv"));
        Map<Integer, Fixture> fixtures = CsvTable.read(folder.resolve("fixtures.csv"), List.of("id", "event",
                        "kickoff_time", "team_h", "team_a", "team_h_score", "team_a_score", "finished"), List.of())
                .stream().map(row -> fixture(season, row, teamCodes))
                .collect(Collectors.toMap(Fixture::fplId, fixture -> fixture, (one, other) -> one,
                        LinkedHashMap::new));

        Map<MatchKey, Row> rows = new LinkedHashMap<>();
        Set<Integer> clubsWithGaps = new HashSet<>();
        for (Row row : CsvTable.read(folder.resolve("gws").resolve("merged_gw.csv"), MATCH_COLUMNS,
                DEFENSIVE_COLUMNS)) {
            Integer code = playerCodes.get(row.number("element"));
            if (code == null) {
                throw new IllegalArgumentException(season + " has a match of unknown player " + row.number("element"));
            }
            if (row.text("position").equals(MANAGER)) {
                continue;
            }
            if (suppressed.contains(code)) {
                Fixture fixture = fixtures.get(row.number("fixture"));
                clubsWithGaps.add(row.flag("was_home") ? fixture.homeTeamCode() : fixture.awayTeamCode());
                continue;
            }
            // Some rows are in the archive twice. That is harmless as long as both say the same.
            Row other = rows.putIfAbsent(new MatchKey(code, row.number("fixture")), row);
            if (other != null && !other.equals(row)) {
                throw new IllegalArgumentException(season + " has two different rows for player " + code
                        + " in match " + row.number("fixture"));
            }
        }

        // FPL has published xG and starts since gameweek 16 of 2022/23. Before that the archive says zero.
        Set<Integer> usable = rows.entrySet().stream().filter(row -> row.getValue().number("starts") == 1)
                .map(row -> row.getKey().fixtureId()).collect(Collectors.toSet());
        rows.keySet().removeIf(key -> !usable.contains(key.fixtureId()));

        List<PlayerMatchStat> matches = new ArrayList<>();
        Map<Integer, Position> positions = new HashMap<>();
        Map<MatchKey, Transfers> transfers = new HashMap<>();
        rows.forEach((key, row) -> {
            matches.add(match(key.playerCode(), row, fixtures.get(key.fixtureId())));
            positions.put(key.playerCode(), position(row));
            transfers.put(key, new Transfers(row.number("transfers_in"), row.number("transfers_out")));
        });
        return ArchiveSeason.of(season, List.copyOf(fixtures.values()), List.copyOf(matches), positions, transfers,
                clubsWithGaps);
    }

    private static Map<Integer, Integer> codes(Path file) {
        return CsvTable.read(file, List.of("id", "code"), List.of()).stream()
                .collect(Collectors.toMap(row -> row.number("id"), row -> row.number("code")));
    }

    private static Position position(Row row) {
        Position position = POSITIONS.get(row.text("position"));
        if (position == null) {
            throw new IllegalArgumentException("Unknown position " + row.text("position"));
        }
        return position;
    }

    private static Fixture fixture(String season, Row row, Map<Integer, Integer> teamCodes) {
        if (!row.flag("finished")) {
            throw new IllegalArgumentException(season + " is not finished");
        }
        return new Fixture(season, row.number("id"), row.number("event"), Instant.parse(row.text("kickoff_time")),
                teamCodes.get(row.number("team_h")), teamCodes.get(row.number("team_a")), 0, 0, true,
                row.number("team_h_score"), row.number("team_a_score"));
    }

    /** The club comes from the match, because the archive's own column may show a club the player joined later. */
    private static PlayerMatchStat match(int code, Row row, Fixture fixture) {
        boolean home = row.flag("was_home");
        return new PlayerMatchStat(fixture.season(), code, fixture.fplId(), fixture.gameweek(), fixture.kickoff(),
                home ? fixture.homeTeamCode() : fixture.awayTeamCode(),
                home ? fixture.awayTeamCode() : fixture.homeTeamCode(), home, row.number("minutes"),
                row.number("starts") == 1, row.number("goals_scored"), row.number("assists"),
                row.decimal("expected_goals"), row.decimal("expected_assists"),
                row.decimal("expected_goals_conceded"), row.number("clean_sheets") == 1,
                row.number("goals_conceded"), row.number("own_goals"), row.number("penalties_saved"),
                row.number("penalties_missed"), row.number("yellow_cards"), row.number("red_cards"),
                row.number("saves"), row.number("bonus"), row.number("bps"), row.decimal("influence"),
                row.decimal("creativity"), row.decimal("threat"), row.number("clearances_blocks_interceptions"),
                row.number("recoveries"), row.number("tackles"), row.number("defensive_contribution"),
                row.number("total_points"), row.number("value"), row.number("selected"));
    }
}
