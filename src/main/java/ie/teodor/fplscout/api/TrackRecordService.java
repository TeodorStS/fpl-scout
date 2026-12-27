package ie.teodor.fplscout.api;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import ie.teodor.fplscout.api.RunResponse.Outcome;
import ie.teodor.fplscout.backtest.BacktestSummary;
import ie.teodor.fplscout.domain.PlayerMatchStat;
import ie.teodor.fplscout.domain.Position;
import ie.teodor.fplscout.persistence.MatchStatStore;
import ie.teodor.fplscout.persistence.ReferenceStore;
import ie.teodor.fplscout.persistence.ScoutRunStore;
import ie.teodor.fplscout.persistence.SuppressedPlayers;
import ie.teodor.fplscout.scoring.ScoredPlayer;
import ie.teodor.fplscout.scoring.ScoutRun;
import ie.teodor.fplscout.scoring.ScoutRun.Type;
import tools.jackson.databind.json.JsonMapper;

/**
 * How good the model has been: its past lists with the real points, and the stored tests on past seasons.
 * Only final lists made before the deadline are shown, because the others prove nothing.
 */
@Service
public class TrackRecordService {

    /** The same number as in the backtest, so that the two can be compared. */
    private static final int PICKS_PER_POSITION = 5;

    private final ScoutRunStore runs;
    private final MatchStatStore matchStats;
    private final ReferenceStore references;
    private final SuppressedPlayers suppressedPlayers;
    private final BacktestResponse backtest;

    public TrackRecordService(ScoutRunStore runs, MatchStatStore matchStats, ReferenceStore references,
            SuppressedPlayers suppressedPlayers, JsonMapper json) {
        this.runs = runs;
        this.matchStats = matchStats;
        this.references = references;
        this.suppressedPlayers = suppressedPlayers;
        this.backtest = readResults(json);
    }

    BacktestResponse backtest() {
        return backtest;
    }

    RunListResponse runs() {
        String season = currentSeason();
        return new RunListResponse(season, runs.finalInTime(season).stream().map(run -> new RunListResponse.Run(
                run.gameweek(), run.modelVersion(), run.deadline(), run.generatedAt())).toList(), RunInfo.SOURCE,
                RunInfo.DISCLAIMER);
    }

    RunResponse run(int gameweek) {
        ScoutRun run = runs.find(currentSeason(), gameweek, Type.FINAL).filter(found -> !found.late())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "There is no final list of this gameweek"));
        List<ScoredPlayer> best = bestOfEachPosition(run);
        Map<Integer, List<PlayerMatchStat>> played = matchStats.playerStatsAfter(run.season(),
                        best.stream().map(ScoredPlayer::playerCode).collect(Collectors.toSet()), run.deadline())
                .stream().collect(Collectors.groupingBy(PlayerMatchStat::playerCode));
        Names names = Names.of(references, run.season());

        List<Outcome> outcomes = new ArrayList<>();
        for (ScoredPlayer pick : best) {
            List<PlayerMatchStat> matches = played.getOrDefault(pick.playerCode(), List.of()).stream()
                    .limit(run.horizonMatches()).toList();
            int rank = (int) outcomes.stream()
                    .filter(outcome -> outcome.player().position() == pick.position()).count() + 1;
            outcomes.add(new Outcome(rank, names.player(pick), ScoutService.round(pick.projectedPoints(), 1),
                    matches.size(), matches.isEmpty() ? null
                    : (Integer) matches.stream().mapToInt(PlayerMatchStat::totalPoints).sum()));
        }
        boolean complete = !outcomes.isEmpty()
                && outcomes.stream().allMatch(outcome -> outcome.matchesPlayed() == run.horizonMatches());
        return new RunResponse(RunInfo.of(run, false), complete, ScoutService.round(best.stream()
                .mapToDouble(ScoredPlayer::projectedPoints).average().orElse(0), 1),
                complete ? ScoutService.round(outcomes.stream().mapToInt(Outcome::points).average().orElse(0), 1)
                        : null, outcomes);
    }

    private String currentSeason() {
        return runs.latest().map(ScoutRun::season).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "There is no list yet"));
    }

    private List<ScoredPlayer> bestOfEachPosition(ScoutRun run) {
        Set<Integer> suppressed = suppressedPlayers.codes();
        List<ScoredPlayer> best = new ArrayList<>();
        for (Position position : Position.values()) {
            run.picks().stream().filter(player -> player.position() == position
                    && !suppressed.contains(player.playerCode())).limit(PICKS_PER_POSITION).forEach(best::add);
        }
        return best;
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
