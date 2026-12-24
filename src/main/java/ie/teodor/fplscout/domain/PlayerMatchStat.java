package ie.teodor.fplscout.domain;

import java.time.Instant;

/**
 * What one player did in one match. A double gameweek gives a player two of these.
 *
 * @param fixtureId            the fixture's {@code fplId}
 * @param teamCode             the club he played for in this match, which may not be his club today
 * @param defensiveContribution number of defensive actions, not the points for them
 * @param priceTenths          75 means £7.5m; null when the source did not say
 * @param selectedBy           how many managers owned him; null when the source did not say
 */
public record PlayerMatchStat(
        String season,
        int playerCode,
        int fixtureId,
        int gameweek,
        Instant kickoff,
        int teamCode,
        int opponentCode,
        boolean wasHome,
        int minutes,
        boolean started,
        int goals,
        int assists,
        double xG,
        double xA,
        double xGC,
        boolean cleanSheet,
        int goalsConceded,
        int ownGoals,
        int penaltiesSaved,
        int penaltiesMissed,
        int yellowCards,
        int redCards,
        int saves,
        int bonus,
        int bps,
        double influence,
        double creativity,
        double threat,
        int clearancesBlocksInterceptions,
        int recoveries,
        int tackles,
        int defensiveContribution,
        int totalPoints,
        Integer priceTenths,
        Integer selectedBy
) {
}
