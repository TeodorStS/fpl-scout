package ie.teodor.fplscout.api;

import com.fasterxml.jackson.annotation.JsonUnwrapped;

/** @param pick its rank is the place among all players of the same position */
public record PlayerResponse(@JsonUnwrapped RunInfo run, Pick pick) {
}
