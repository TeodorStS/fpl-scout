package ie.teodor.fplscout.fplclient.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.annotation.JsonNaming;

@JsonIgnoreProperties(ignoreUnknown = true)
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)

public record ElementDto(
    int id,
        int code,
        String webName,
        int team,
        int elementType,
        int nowCost,
        int totalPoints,
        String status,
        Integer chanceOfPlayingThisRound,
        Integer chanceOfPlayingNextRound,
        String selectedByPercent,
        int transfersInEvent,
        int transfersOutEvent,
        int costChangeEvent,
        Integer penaltiesOrder,
        Integer directFreekicksOrder,
        Integer cornersAndIndirectFreekicksOrder,
        String epNext,
        String expectedGoals
)
{
    
}
