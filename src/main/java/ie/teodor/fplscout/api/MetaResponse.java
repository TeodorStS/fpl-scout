package ie.teodor.fplscout.api;

import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonUnwrapped;

/** @param nextDeadline null when the season has no deadline left */
public record MetaResponse(@JsonUnwrapped RunInfo run, Integer nextGameweek, Instant nextDeadline) {
}
