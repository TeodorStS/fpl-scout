package ie.teodor.fplscout.scoring;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import ie.teodor.fplscout.domain.FixtureSnapshot;
import ie.teodor.fplscout.domain.FixtureSnapshot.PlannedMatch;
import ie.teodor.fplscout.domain.PlayerMatchStat;
import ie.teodor.fplscout.domain.PlayerSnapshot;
import ie.teodor.fplscout.domain.Position;
import ie.teodor.fplscout.domain.ScoringRules;
import ie.teodor.fplscout.domain.SnapshotSource;
import ie.teodor.fplscout.domain.TeamMatchStat;

/** A small made-up season in which every number can be chosen. Gameweek 20 is about to be played. */
public class Football {

    static final String SEASON = "2026-27";
    static final int NOW = 20;
    static final Instant DEADLINE = Instant.parse("2027-01-05T18:00:00Z");
    static final ModelParameters PARAMETERS = ModelParameters.DEFAULT;

    static final ScoringRules RULES = rules(2);

    final List<PlayerSnapshot> snapshots = new ArrayList<>();
    final List<PlayerMatchStat> playerMatches = new ArrayList<>();
    final List<TeamMatchStat> teamMatches = new ArrayList<>();
    final List<PlannedMatch> planned = new ArrayList<>();

    static ScoringRules rules(int defensiveContribution) {
        return new ScoringRules(2, 1,
                Map.of(Position.GKP, 10, Position.DEF, 6, Position.MID, 5, Position.FWD, 4), 3,
                Map.of(Position.GKP, 4, Position.DEF, 4, Position.MID, 1, Position.FWD, 0),
                Map.of(Position.GKP, -1, Position.DEF, -1, Position.MID, 0, Position.FWD, 0), 1, -1,
                Map.of(Position.GKP, 0, Position.DEF, defensiveContribution, Position.MID, defensiveContribution,
                        Position.FWD, defensiveContribution),
                Map.of(Position.DEF, 10, Position.MID, 12, Position.FWD, 12));
    }

    static Instant deadlineOf(int gameweek) {
        return DEADLINE.minus(Duration.ofDays(7L * (NOW - gameweek)));
    }

    public GameweekView view() {
        return new InMemoryGameweekView(new FixtureSnapshot(SEASON, NOW, DEADLINE, DEADLINE, SnapshotSource.DEADLINE,
                List.copyOf(planned)), RULES, List.copyOf(snapshots), List.copyOf(playerMatches),
                List.copyOf(teamMatches));
    }

    PlayerSnapshot player(int code, int team, Position position, int price) {
        return snapshot(NOW, code, team, position, price, "a", null);
    }

    PlayerSnapshot snapshot(int gameweek, int code, int team, Position position, int price, String status,
            Integer chance) {
        PlayerSnapshot snapshot = new PlayerSnapshot(SEASON, gameweek, deadlineOf(gameweek), deadlineOf(gameweek),
                SnapshotSource.DEADLINE, code, team, position, price, 9.0, status, null, chance, 300, 100, 0, null,
                null, null, null, 1);
        snapshots.add(snapshot);
        return snapshot;
    }

    /** A match in this gameweek. Its cards, saves, bonus and defensive actions are 0. */
    void played(PlayerSnapshot player, int gameweek, boolean started, int minutes, double xG, double xA) {
        playerMatches.add(match(player, gameweek, started, minutes, xG, xA));
    }

    static PlayerMatchStat match(PlayerSnapshot player, int gameweek, boolean started, int minutes, double xG,
            double xA) {
        return new PlayerMatchStat(SEASON, player.playerCode(), gameweek * 100 + player.teamCode(), gameweek,
                deadlineOf(gameweek).plus(Duration.ofHours(20)), player.teamCode(), 99, true, minutes, started, 0, 0,
                xG, xA, 0, false, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, null, null);
    }

    /** Both clubs' rows of one match, with goals equal to the xG so that both say the same. */
    void result(int gameweek, int home, int away, double homeXg, double awayXg) {
        Instant kickoff = deadlineOf(gameweek).plus(Duration.ofHours(20));
        int id = teamMatches.size();
        teamMatches.add(new TeamMatchStat(SEASON, home, id, gameweek, kickoff, away, true, (int) Math.round(homeXg),
                (int) Math.round(awayXg), homeXg, awayXg, true));
        teamMatches.add(new TeamMatchStat(SEASON, away, id, gameweek, kickoff, home, false,
                (int) Math.round(awayXg), (int) Math.round(homeXg), awayXg, homeXg, true));
    }

    void plan(int fixture, int gameweek, int home, int away) {
        planned.add(new PlannedMatch(fixture, gameweek,
                deadlineOf(gameweek).plus(Duration.ofHours(20 + fixture % 48)), home, away));
    }

    /** Four clubs that have played each other for 19 gameweeks, eleven starters and three substitutes each. */
    public static Football season() {
        Football season = new Football();
        for (int gameweek = 1; gameweek < NOW; gameweek++) {
            int shift = gameweek % 3;
            int[][] pairs = {{1, 2, 3, 4}, {3, 1, 4, 2}, {4, 1, 2, 3}};
            int[] pair = pairs[shift];
            season.result(gameweek, pair[0], pair[1], 1 + 0.2 * pair[0], 1.4 - 0.1 * pair[1]);
            season.result(gameweek, pair[2], pair[3], 1 + 0.2 * pair[2], 1.4 - 0.1 * pair[3]);
        }
        for (int gameweek = NOW; gameweek < NOW + 4; gameweek++) {
            season.plan(gameweek * 10, gameweek, gameweek % 2 == 0 ? 1 : 2, gameweek % 2 == 0 ? 2 : 1);
            season.plan(gameweek * 10 + 1, gameweek, gameweek % 2 == 0 ? 3 : 4, gameweek % 2 == 0 ? 4 : 3);
        }
        Position[] positions = {Position.GKP, Position.DEF, Position.DEF, Position.DEF, Position.DEF, Position.MID,
                Position.MID, Position.MID, Position.MID, Position.FWD, Position.FWD, Position.DEF, Position.MID,
                Position.FWD};
        for (int team = 1; team <= 4; team++) {
            for (int i = 0; i < positions.length; i++) {
                PlayerSnapshot player = season.player(team * 100 + i, team, positions[i], 50 + (i * 7 + team) % 20);
                double threat = switch (positions[i]) {
                    case GKP -> 0;
                    case DEF -> 0.04;
                    case MID -> 0.15;
                    case FWD -> 0.35;
                } * (1 + 0.1 * (i % 3) + 0.05 * team);
                for (int gameweek = 1; gameweek < NOW; gameweek++) {
                    boolean starts = i < 11 && (gameweek + i) % 9 != 0;
                    int minutes = starts ? 90 - (i * gameweek) % 40 : (gameweek + i) % 2 == 0 ? 20 : 0;
                    season.played(player, gameweek, starts, minutes, threat * minutes / 90,
                            threat * 0.7 * minutes / 90);
                }
            }
        }
        return season;
    }
}
