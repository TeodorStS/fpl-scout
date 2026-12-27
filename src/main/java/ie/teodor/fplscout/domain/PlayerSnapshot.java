package ie.teodor.fplscout.domain;

import java.time.Instant;

/**
 * What was known about one player just before a deadline. FPL overwrites all of it afterwards.
 *
 * @param gameweek             the gameweek this deadline belongs to, so the one about to be played
 * @param capturedAt           when FPL sent it, always before the deadline
 * @param priceTenths          75 means £7.5m
 * @param status               FPL's letter: a available, d doubtful, i injured, s suspended, u unavailable, n not eligible
 * @param chanceThisGameweek   percent; null when FPL has no doubt to report. "This" is the gameweek before the deadline
 * @param chanceNextGameweek   the same for the gameweek about to be played
 * @param penaltiesOrder       1 for the first taker; null for players without a place in the order
 * @param fplProjectionNext    FPL's own expected points. Only a baseline to compare with, never model input
 */
public record PlayerSnapshot(
        String season,
        int gameweek,
        Instant deadline,
        Instant capturedAt,
        SnapshotSource source,
        int playerCode,
        int teamCode,
        Position position,
        int priceTenths,
        double ownershipPct,
        String status,
        Integer chanceThisGameweek,
        Integer chanceNextGameweek,
        int transfersInEvent,
        int transfersOutEvent,
        int costChangeEvent,
        Integer penaltiesOrder,
        Integer directFreeKicksOrder,
        Integer cornersOrder,
        Double fplProjectionNext,
        int schemaVersion
) {
}
