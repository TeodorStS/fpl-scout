package ie.teodor.fplscout.fplclient.dto;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** {@code element-summary/{id}}: one player's matches so far this season, one row per match. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ElementSummaryDto(List<MatchStatsDto> history) {
}
