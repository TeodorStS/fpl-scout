package ie.teodor.fplscout.fplclient.dto;

import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.annotation.JsonNaming;

/** A gameweek. FPL calls it an "event". */
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record EventDto(
        int id,
        String name,
        Instant deadlineTime,
        boolean finished,
        boolean dataChecked,
        boolean isPrevious,
        boolean isCurrent,
        boolean isNext
) {
}
