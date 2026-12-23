package ie.teodor.fplscout.fplclient.dto;

import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * One match. {@code gameweek} and {@code kickoffTime} are null while a match is postponed, and the
 * scores are null until it starts, so those four are nullable types.
 *
 * <p>Names are written out because the snake_case strategy turns {@code teamHScore} into
 * {@code team_hscore}, which would silently leave the score null.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record FixtureDto(
        int id,
        int code,
        @JsonProperty("event") Integer gameweek,
        @JsonProperty("kickoff_time") Instant kickoffTime,
        boolean finished,
        @JsonProperty("finished_provisional") boolean finishedProvisional,
        @JsonProperty("team_h") int homeTeamId,
        @JsonProperty("team_a") int awayTeamId,
        @JsonProperty("team_h_score") Integer homeScore,
        @JsonProperty("team_a_score") Integer awayScore,
        @JsonProperty("team_h_difficulty") int homeDifficulty,
        @JsonProperty("team_a_difficulty") int awayDifficulty
) {
}
