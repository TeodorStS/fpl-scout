package ie.teodor.fplscout.fplclient.dto;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import tools.jackson.databind.JsonNode;

/**
 * The parts of {@code bootstrap-static} this project uses.
 *
 * @param gameConfig settings, scoring rules included; kept as it is so that a change in it can't break the rest
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record BootstrapDto(
        List<EventDto> events,
        List<TeamDto> teams,
        List<ElementDto> elements,
        @JsonProperty("game_config") JsonNode gameConfig
) {
}
