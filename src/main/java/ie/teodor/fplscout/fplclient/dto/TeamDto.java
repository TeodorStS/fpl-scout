package ie.teodor.fplscout.fplclient.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.annotation.JsonNaming;

/** A club as FPL sends it. {@code id} is reassigned every season; {@code code} is the stable key. */
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record TeamDto(
        int id,
        int code,
        String name,
        String shortName
) {
}
