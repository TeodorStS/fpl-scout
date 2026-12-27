package ie.teodor.fplscout.api;

import java.util.List;

import ie.teodor.fplscout.backtest.BacktestSummary;

/** The stored tests on past seasons, newest season first. */
public record BacktestResponse(List<BacktestSummary> results, String source, String disclaimer) {
}
