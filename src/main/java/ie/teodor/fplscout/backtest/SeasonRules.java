package ie.teodor.fplscout.backtest;

import java.util.Map;

import ie.teodor.fplscout.domain.Position;
import ie.teodor.fplscout.domain.ScoringRules;

/** The scoring rules of past seasons, which the archive doesn't hold. */
final class SeasonRules {

    private SeasonRules() {
    }

    /** @param season for example "2024-25" */
    static ScoringRules of(String season) {
        int firstYear = Integer.parseInt(season.substring(0, 4));
        int keeperGoal = firstYear >= 2024 ? 10 : 6;
        int defensive = firstYear >= 2025 ? 2 : 0;
        return new ScoringRules(2, 1,
                Map.of(Position.GKP, keeperGoal, Position.DEF, 6, Position.MID, 5, Position.FWD, 4), 3,
                Map.of(Position.GKP, 4, Position.DEF, 4, Position.MID, 1, Position.FWD, 0),
                Map.of(Position.GKP, -1, Position.DEF, -1, Position.MID, 0, Position.FWD, 0), 1, -1,
                Map.of(Position.GKP, 0, Position.DEF, defensive, Position.MID, defensive, Position.FWD, defensive),
                Map.of(Position.DEF, 10, Position.MID, 12, Position.FWD, 12));
    }
}
