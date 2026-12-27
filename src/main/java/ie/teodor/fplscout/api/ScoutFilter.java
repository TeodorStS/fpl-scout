package ie.teodor.fplscout.api;

import java.math.BigDecimal;
import java.util.List;

import ie.teodor.fplscout.domain.Position;
import ie.teodor.fplscout.scoring.ScoredPlayer;
import ie.teodor.fplscout.scoring.Warning;

/** @param positions empty means all; {@code maxPrice} and {@code maxOwnership} are null without a limit */
record ScoutFilter(List<Position> positions, BigDecimal maxPrice, BigDecimal maxOwnership, boolean includeDoubtful) {

    boolean accepts(ScoredPlayer player) {
        return (positions.isEmpty() || positions.contains(player.position()))
                && (maxPrice == null || BigDecimal.valueOf(player.priceTenths(), 1).compareTo(maxPrice) <= 0)
                && (maxOwnership == null || BigDecimal.valueOf(player.ownershipPct()).compareTo(maxOwnership) <= 0)
                && (includeDoubtful || player.reason().warnings().stream().noneMatch(Warning::isAboutFitness));
    }
}
