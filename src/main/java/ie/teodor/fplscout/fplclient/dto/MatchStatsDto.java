package ie.teodor.fplscout.fplclient.dto;

import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.annotation.JsonNaming;

/**
 * What a player did. FPL uses the same field names in two places: a row of {@code element-summary},
 * which is one match, and the {@code stats} of {@code event/{gw}/live}, which add up a whole gameweek.
 *
 * <p>The first six fields exist only in {@code element-summary} and are null otherwise.
 * {@code expected_*} and the ICT numbers arrive as text.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record MatchStatsDto(
        Integer fixture,
        Integer round,
        Boolean wasHome,
        Instant kickoffTime,
        Integer value,
        Integer selected,
        int minutes,
        int starts,
        int goalsScored,
        int assists,
        String expectedGoals,
        String expectedAssists,
        String expectedGoalsConceded,
        int cleanSheets,
        int goalsConceded,
        int ownGoals,
        int penaltiesSaved,
        int penaltiesMissed,
        int yellowCards,
        int redCards,
        int saves,
        int bonus,
        int bps,
        String influence,
        String creativity,
        String threat,
        int clearancesBlocksInterceptions,
        int recoveries,
        int tackles,
        int defensiveContribution,
        int totalPoints
) {
}
