package ie.teodor.fplscout.api;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import ie.teodor.fplscout.api.RunResponse.Outcome;
import ie.teodor.fplscout.domain.PlayerMatchStat;
import ie.teodor.fplscout.domain.Position;
import ie.teodor.fplscout.domain.TeamMatchStat;
import ie.teodor.fplscout.persistence.MatchStatStore;
import ie.teodor.fplscout.persistence.ReferenceStore;
import ie.teodor.fplscout.persistence.ScoutRunStore;
import ie.teodor.fplscout.persistence.SuppressedPlayers;
import ie.teodor.fplscout.scoring.ScoredPlayer;
import ie.teodor.fplscout.scoring.ScoredPlayer.Upcoming;
import ie.teodor.fplscout.scoring.ScoutRun;
import ie.teodor.fplscout.scoring.ScoutRun.Type;
import ie.teodor.fplscout.scoring.Warning;

/**
 * Compares the best picks of past final lists with the real points. A result is kept for some minutes, and
 * only one is worked out at a time, because each needs a whole list from the database.
 */
@Component
class PastLists {

    /** The same number as in the backtest, so that the two can be compared. */
    private static final int PICKS_PER_POSITION = 5;

    private static final Duration KEPT_FOR = Duration.ofMinutes(10);

    private record Kept(RunResponse result, Instant since) {
    }

    /** One match of one club. Two clubs meet only once a season at each ground, also when a match is moved. */
    private record Meeting(int teamCode, int opponentCode, boolean home) {
    }

    private final ScoutRunStore runs;
    private final MatchStatStore matchStats;
    private final ReferenceStore references;
    private final SuppressedPlayers suppressedPlayers;
    private final Clock clock;

    private final Map<Integer, Kept> kept = new HashMap<>();
    private Set<Integer> suppressed = Set.of();

    PastLists(ScoutRunStore runs, MatchStatStore matchStats, ReferenceStore references,
            SuppressedPlayers suppressedPlayers, Clock clock) {
        this.runs = runs;
        this.matchStats = matchStats;
        this.references = references;
        this.suppressedPlayers = suppressedPlayers;
        this.clock = clock;
    }

    /** All final lists of the season that were made in time, newest first. */
    synchronized List<RunResponse> all(String season) {
        forgetIfSomeoneWasSuppressed();
        List<RunResponse> results = new ArrayList<>();
        for (ScoutRun run : runs.finalInTime(season)) {
            result(run).ifPresent(results::add);
        }
        return results;
    }

    synchronized Optional<RunResponse> one(String season, int gameweek) {
        forgetIfSomeoneWasSuppressed();
        return runs.finalInTime(season).stream().filter(run -> run.gameweek() == gameweek).findFirst()
                .flatMap(this::result);
    }

    /** An objection must work at once. */
    private void forgetIfSomeoneWasSuppressed() {
        Set<Integer> codes = suppressedPlayers.codes();
        if (!codes.equals(suppressed)) {
            kept.clear();
            suppressed = codes;
        }
    }

    /** @param run without its picks */
    private Optional<RunResponse> result(ScoutRun run) {
        Instant now = clock.instant();
        Kept known = kept.get(run.gameweek());
        if (known != null && known.result().run().generatedAt().equals(run.generatedAt())
                && now.isBefore(known.since().plus(KEPT_FOR))) {
            return Optional.of(known.result());
        }
        Optional<RunResponse> result = runs.find(run.season(), run.gameweek(), Type.FINAL).map(this::workOut);
        result.ifPresent(found -> kept.put(run.gameweek(), new Kept(found, now)));
        return result;
    }

    private RunResponse workOut(ScoutRun run) {
        List<ScoredPlayer> best = bestOfEachPosition(run);
        Map<Integer, List<PlayerMatchStat>> rows = matchStats.playerStatsAfter(run.season(),
                        best.stream().map(ScoredPlayer::playerCode).collect(Collectors.toSet()), run.deadline())
                .stream().collect(Collectors.groupingBy(PlayerMatchStat::playerCode));
        Set<Meeting> played = matchStats.teamStatsAfter(run.season(), run.deadline()).stream()
                .map(PastLists::meeting).collect(Collectors.toSet());
        Names names = Names.of(references, run.season());

        List<Outcome> outcomes = new ArrayList<>();
        boolean complete = !best.isEmpty();
        for (ScoredPlayer pick : best) {
            Set<Meeting> covered = pick.upcoming().stream().map(match -> meeting(pick, match))
                    .collect(Collectors.toSet());
            int matchesPlayed = (int) covered.stream().filter(played::contains).count();
            complete &= matchesPlayed == covered.size();
            // A match without a row of the player counts as 0: he has left the club or the league. The backtest
            // differs in one case, because it counts the points of a player who moved at his new club.
            int points = rows.getOrDefault(pick.playerCode(), List.of()).stream()
                    .filter(row -> covered.contains(meeting(row))).mapToInt(PlayerMatchStat::totalPoints).sum();
            int rank = (int) outcomes.stream()
                    .filter(outcome -> outcome.player().position() == pick.position()).count() + 1;
            outcomes.add(new Outcome(rank, names.player(pick), ScoutService.round(pick.projectedPoints(), 1),
                    matchesPlayed, matchesPlayed == 0 ? null : (Integer) points));
        }
        return new RunResponse(RunInfo.of(run, false), complete, ScoutService.round(best.stream()
                .mapToDouble(ScoredPlayer::projectedPoints).average().orElse(0), 1),
                complete ? ScoutService.round(outcomes.stream()
                        .mapToInt(outcome -> outcome.points() == null ? 0 : outcome.points()).average().orElse(0), 1)
                        : null, outcomes);
    }

    /** As the picks page showed them: it hides players who may not be able to play. */
    private List<ScoredPlayer> bestOfEachPosition(ScoutRun run) {
        List<ScoredPlayer> best = new ArrayList<>();
        for (Position position : Position.values()) {
            run.picks().stream().filter(player -> player.position() == position
                    && !suppressed.contains(player.playerCode())
                    && player.reason().warnings().stream().noneMatch(Warning::isAboutFitness))
                    .limit(PICKS_PER_POSITION).forEach(best::add);
        }
        return best;
    }

    private static Meeting meeting(ScoredPlayer pick, Upcoming match) {
        return new Meeting(pick.teamCode(), match.opponentCode(), match.home());
    }

    private static Meeting meeting(TeamMatchStat row) {
        return new Meeting(row.teamCode(), row.opponentCode(), row.wasHome());
    }

    private static Meeting meeting(PlayerMatchStat row) {
        return new Meeting(row.teamCode(), row.opponentCode(), row.wasHome());
    }
}
