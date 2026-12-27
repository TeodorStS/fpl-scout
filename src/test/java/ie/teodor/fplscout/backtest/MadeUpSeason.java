package ie.teodor.fplscout.backtest;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import ie.teodor.fplscout.backtest.ArchiveSeason.MatchKey;
import ie.teodor.fplscout.backtest.ArchiveSeason.Transfers;
import ie.teodor.fplscout.domain.Fixture;
import ie.teodor.fplscout.domain.PlayerMatchStat;
import ie.teodor.fplscout.domain.Position;

/** Eight clubs with sixteen players each and random points, always the same for the same seed. */
class MadeUpSeason {

    static final int CLUBS = 8;
    static final int GAMEWEEKS = 20;
    static final Instant START = Instant.parse("2025-08-16T14:00:00Z");

    private static final Position[] SQUAD = {Position.GKP, Position.DEF, Position.DEF, Position.DEF, Position.DEF,
            Position.MID, Position.MID, Position.MID, Position.MID, Position.FWD, Position.FWD, Position.GKP,
            Position.DEF, Position.MID, Position.FWD, Position.FWD};

    final List<Fixture> fixtures = new ArrayList<>();
    final List<PlayerMatchStat> matches = new ArrayList<>();
    final Map<Integer, Position> positions = new HashMap<>();
    final Map<MatchKey, Transfers> transfers = new HashMap<>();

    MadeUpSeason(long seed) {
        Random random = new Random(seed);
        for (int gameweek = 1; gameweek <= GAMEWEEKS; gameweek++) {
            for (int pair = 0; pair < CLUBS / 2; pair++) {
                int home = 1 + (pair + gameweek) % CLUBS;
                int away = 1 + (pair + gameweek + CLUBS / 2) % CLUBS;
                Fixture match = new Fixture("2025-26", gameweek * 10 + pair, gameweek,
                        START.plus(Duration.ofDays(7L * gameweek)).plus(Duration.ofHours(pair)), home, away, 0, 0, true,
                        random.nextInt(4), random.nextInt(4));
                fixtures.add(match);
                squad(match, home, away, true, random);
                squad(match, away, home, false, random);
            }
        }
    }

    ArchiveSeason build() {
        return ArchiveSeason.of("2025-26", List.copyOf(fixtures), List.copyOf(matches), positions, transfers,
                Set.of());
    }

    private void squad(Fixture match, int club, int opponent, boolean home, Random random) {
        for (int i = 0; i < SQUAD.length; i++) {
            int code = club * 100 + i;
            boolean starts = i < 11 && random.nextInt(10) > 0;
            int minutes = starts ? 60 + random.nextInt(31) : random.nextInt(3) == 0 ? 20 : 0;
            positions.put(code, SQUAD[i]);
            transfers.put(new MatchKey(code, match.fplId()),
                    new Transfers(random.nextInt(1000), random.nextInt(1000)));
            matches.add(row(match, code, club, opponent, home, minutes, starts, random.nextDouble() * minutes / 200,
                    minutes == 0 ? 0 : random.nextInt(12), 45 + 3 * (i % 5)));
        }
    }

    static PlayerMatchStat row(Fixture match, int code, int club, int opponent, boolean home, int minutes,
            boolean started, double xG, int points, int price) {
        return new PlayerMatchStat(match.season(), code, match.fplId(), match.gameweek(), match.kickoff(), club,
                opponent, home, minutes, started, 0, 0, xG, xG / 2, 1, false, 1, 0, 0, 0, 0, 0, 0, points / 4, 10, 0, 0,
                0, 0, 0, 0, 0, points, price, 100);
    }
}
