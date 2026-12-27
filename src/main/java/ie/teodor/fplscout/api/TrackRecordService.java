package ie.teodor.fplscout.api;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import ie.teodor.fplscout.backtest.BacktestSummary;
import tools.jackson.databind.json.JsonMapper;

/**
 * How good the model has been: its past lists with the real points, and the stored tests on past seasons.
 * Only final lists made before the deadline are shown, because the others prove nothing.
 */
@Service
public class TrackRecordService {

    private final CurrentList current;
    private final PastLists pastLists;
    private final BacktestResponse backtest;

    TrackRecordService(CurrentList current, PastLists pastLists, JsonMapper json) {
        this.current = current;
        this.pastLists = pastLists;
        this.backtest = readResults(json);
    }

    BacktestResponse backtest() {
        return backtest;
    }

    RunListResponse runs() {
        String season = current.get().run().season();
        return new RunListResponse(season, pastLists.all(season).stream().map(result -> new RunListResponse.Run(
                result.run().asOfGameweek(), result.run().modelVersion(), result.run().deadline(),
                result.run().generatedAt(), result.complete(), result.averageProjectedPoints(),
                result.averagePoints())).toList(), RunInfo.SOURCE, RunInfo.DISCLAIMER);
    }

    RunResponse run(int gameweek) {
        return pastLists.one(current.get().run().season(), gameweek)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "There is no final list of this gameweek"));
    }

    /** They are part of the app, so an unreadable one must stop it from starting. */
    private static BacktestResponse readResults(JsonMapper json) {
        List<BacktestSummary> results = new ArrayList<>();
        try {
            for (Resource file : new PathMatchingResourcePatternResolver().getResources("classpath*:backtest/*.json")) {
                try (InputStream content = file.getInputStream()) {
                    results.add(json.readValue(content, BacktestSummary.class));
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException("The stored backtest results could not be read", e);
        }
        results.sort(Comparator.comparing(BacktestSummary::testSeason).reversed());
        return new BacktestResponse(List.copyOf(results), RunInfo.SOURCE, RunInfo.DISCLAIMER);
    }
}
