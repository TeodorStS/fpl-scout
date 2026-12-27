package ie.teodor.fplscout.api;

import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonUnwrapped;

/**
 * @param nextDeadline null when the season has no deadline left
 * @param contactEmail for players and visitors; null until one is set on the server
 */
public record MetaResponse(@JsonUnwrapped RunInfo run, Integer nextGameweek, Instant nextDeadline,
        String contactEmail) {
}
