package ie.teodor.fplscout.backtest;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import ie.teodor.fplscout.domain.PlayerMatchStat;
import ie.teodor.fplscout.domain.TeamMatchStat;
import ie.teodor.fplscout.scoring.GameweekView;
import ie.teodor.fplscout.scoring.ModelParameters;
import ie.teodor.fplscout.scoring.PlayerProjection;
import ie.teodor.fplscout.scoring.ScoutModel;
import ie.teodor.fplscout.scoring.Signals;

/** Replays a season: stands at every deadline, lets the model project, and only then looks at what happened. */
public class Backtest {

    /** With fewer gameweeks behind it there is too little to go on, so a season starts at gameweek 6. */
    static final int GAMEWEEKS_BEFORE = 5;

    private final ModelParameters parameters;
    private final ScoutModel model;

    public Backtest(ModelParameters parameters) {
        this.parameters = parameters;
        this.model = new ScoutModel(parameters);
    }

    /** @param before the season before, or null */
    List<Moment> replay(ArchiveSeason season, ArchiveSeason before) {
        return season.snapshots().keySet().parallelStream()
                .filter(gameweek -> hasEnoughBehind(season, gameweek) && hasEnoughAhead(season, gameweek))
                .map(gameweek -> at(season, before, gameweek)).toList();
    }

    private static boolean hasEnoughBehind(ArchiveSeason season, int gameweek) {
        return season.playerMatches().stream().map(PlayerMatchStat::gameweek).filter(played -> played < gameweek)
                .distinct().count() >= GAMEWEEKS_BEFORE;
    }

    /** At the end of a season the clubs have fewer matches left than a list looks ahead. */
    private boolean hasEnoughAhead(ArchiveSeason season, int gameweek) {
        Map<Integer, Long> ahead = season.teamMatches().stream()
                .filter(match -> match.kickoff().isAfter(season.deadline(gameweek)))
                .collect(Collectors.groupingBy(TeamMatchStat::teamCode, Collectors.counting()));
        long clubs = season.teamMatches().stream().map(TeamMatchStat::teamCode).distinct().count();
        return ahead.values().stream().filter(matches -> matches >= parameters.horizonMatches()).count() == clubs;
    }

    private Moment at(ArchiveSeason season, ArchiveSeason before, int gameweek) {
        GameweekView view = new ArchiveGameweekView(season, before, gameweek);
        List<PlayerProjection> everyone = model.project(view);
        Signals signals = new Signals(parameters, view.rules(), everyone);

        Map<Integer, List<PlayerMatchStat>> future = season.playerMatches().stream()
                .filter(match -> match.kickoff().isAfter(view.asOf()))
                .sorted(Comparator.comparing(PlayerMatchStat::kickoff))
                .collect(Collectors.groupingBy(PlayerMatchStat::playerCode, Collectors.collectingAndThen(
                        Collectors.toList(), matches -> matches.stream().limit(parameters.horizonMatches()).toList())));
        Map<Integer, TeamMatchStat> results = season.teamMatches().stream()
                .filter(match -> match.kickoff().isAfter(view.asOf()))
                .collect(Collectors.toMap(TeamMatchStat::teamCode, Function.identity(),
                        (one, other) -> one.kickoff().isBefore(other.kickoff()) ? one : other));
        return new Moment(view, everyone.stream()
                .filter(player -> player.matchesConsidered() >= parameters.minimumMatches()).toList(),
                everyone.stream().filter(signals::isLikelyStarter).toList(), future, results);
    }
}
