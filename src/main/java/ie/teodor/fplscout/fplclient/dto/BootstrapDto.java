package ie.teodor.fplscout.fplclient.dto;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** The parts of {@code bootstrap-static} this project uses: gameweeks, clubs and players. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record BootstrapDto(
        List<EventDto> events,
        List<TeamDto> teams,
        List<ElementDto> elements
) {
}
