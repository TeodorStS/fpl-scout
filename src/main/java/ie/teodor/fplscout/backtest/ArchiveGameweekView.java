package ie.teodor.fplscout.backtest;

import java.util.List;
import java.util.stream.Stream;

import ie.teodor.fplscout.domain.FixtureSnapshot;
import ie.teodor.fplscout.domain.FixtureSnapshot.PlannedMatch;
import ie.teodor.fplscout.domain.SnapshotSource;
import ie.teodor.fplscout.scoring.InMemoryGameweekView;

/**
 * What was known at one deadline of a past season. The view itself hides everything from after it.
 *
 * <p>Two things differ from the live app. The archive doesn't say who was injured, so everybody counts as
 * fit. And it has only the final fixture list, so a match that was moved later is already on its new date.
 */
public class ArchiveGameweekView extends InMemoryGameweekView {

    /** @param before the season before, or null */
    public ArchiveGameweekView(ArchiveSeason season, ArchiveSeason before, int gameweek) {
        super(fixtures(season, gameweek), season.rules(), season.snapshots().get(gameweek),
                both(season.playerMatches(), before == null ? List.of() : before.playerMatches()),
                both(season.teamMatches(), before == null ? List.of() : before.teamMatches()));
    }

    private static FixtureSnapshot fixtures(ArchiveSeason season, int gameweek) {
        return new FixtureSnapshot(season.id(), gameweek, season.deadline(gameweek), season.deadline(gameweek),
                SnapshotSource.DAILY, season.fixtures().stream().map(match -> new PlannedMatch(match.fplId(),
                        match.gameweek(), match.kickoff(), match.homeTeamCode(), match.awayTeamCode())).toList());
    }

    private static <T> List<T> both(List<T> one, List<T> other) {
        return Stream.concat(one.stream(), other.stream()).toList();
    }
}
