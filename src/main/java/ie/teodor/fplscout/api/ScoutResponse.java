package ie.teodor.fplscout.api;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonUnwrapped;

/** @param total how many players match the filters, of which {@code picks} may hold only the first */
public record ScoutResponse(@JsonUnwrapped RunInfo run, int total, List<Pick> picks) {
}
