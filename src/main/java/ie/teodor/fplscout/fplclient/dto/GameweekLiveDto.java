package ie.teodor.fplscout.fplclient.dto;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** {@code event/{gw}/live}: every player's numbers for one gameweek. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record GameweekLiveDto(List<PlayerDto> elements) {

    /**
     * @param stats   added up over all the player's matches in the gameweek
     * @param explain one entry per match his club played in the gameweek
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PlayerDto(int id, MatchStatsDto stats, List<MatchDto> explain) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record MatchDto(int fixture) {
    }
}
