package ie.teodor.fplscout.ingestion;

import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;

import ie.teodor.fplscout.domain.Season;
import ie.teodor.fplscout.fplclient.dto.ElementDto;
import ie.teodor.fplscout.fplclient.dto.EventDto;
import ie.teodor.fplscout.fplclient.dto.FixtureDto;
import ie.teodor.fplscout.fplclient.dto.TeamDto;

/** What the newest raw copies say, arranged for the questions the match stats need answered. */
class SeasonState {

    /** The UTC day of the bootstrap copy, such as "2026-12-23". */
    final String day;
    final Season season;
    /** Everyone in the game except suppressed players. */
    final List<ElementDto> players;
    /** The FPL ids of everyone in the copy. */
    final Set<Integer> playerIds;
    /** By this season's FPL id. */
    final Map<Integer, FixtureDto> fixtures;
    /** Finished gameweeks whose data FPL has checked, so the numbers are final. */
    final Set<Integer> finalGameweeks = new TreeSet<>();
    /** True from a gameweek's deadline until FPL has checked its data. */
    final boolean gameweekInProgress;

    private final Map<Integer, Integer> teamCodes;
    private final Set<Integer> clubsWithSuppressedPlayers;

    /**
     * @param suppressed      codes of suppressed players
     * @param incompleteClubs codes of the clubs they play for this season
     */
    SeasonState(RawCopies.Newest newest, Set<Integer> suppressed, Set<Integer> incompleteClubs) {
        day = newest.fetchedAt().atZone(ZoneOffset.UTC).toLocalDate().toString();
        season = newest.season();
        players = newest.bootstrap().elements().stream()
                .filter(player -> !suppressed.contains(player.code())).toList();
        playerIds = newest.bootstrap().elements().stream().map(ElementDto::id).collect(Collectors.toSet());
        fixtures = newest.fixtures().stream().collect(Collectors.toMap(FixtureDto::id, Function.identity()));
        teamCodes = newest.bootstrap().teams().stream().collect(Collectors.toMap(TeamDto::id, TeamDto::code));
        clubsWithSuppressedPlayers = incompleteClubs;

        // The two copies can be from different moments, so the fixtures have to agree with the gameweek.
        for (EventDto event : newest.bootstrap().events()) {
            List<FixtureDto> matches = fixturesOf(event.id());
            if (isFinal(event) && !matches.isEmpty() && matches.stream().allMatch(FixtureDto::finished)) {
                finalGameweeks.add(event.id());
            }
        }
        gameweekInProgress = newest.bootstrap().events().stream()
                .anyMatch(event -> event.isCurrent() && !finalGameweeks.contains(event.id()));
    }

    List<FixtureDto> fixturesOf(int gameweek) {
        return fixtures.values().stream()
                .filter(fixture -> Integer.valueOf(gameweek).equals(fixture.gameweek())).toList();
    }

    /** How many matches each club has in a gameweek, by this season's team id. */
    Map<Integer, Integer> matchesPerTeam(int gameweek) {
        Map<Integer, Integer> matches = new HashMap<>();
        for (FixtureDto fixture : fixturesOf(gameweek)) {
            matches.merge(fixture.homeTeamId(), 1, Integer::sum);
            matches.merge(fixture.awayTeamId(), 1, Integer::sum);
        }
        return matches;
    }

    int teamCode(int teamId) {
        Integer code = teamCodes.get(teamId);
        if (code == null) {
            throw new ReferenceDataException("unknown team id " + teamId);
        }
        return code;
    }

    boolean hasSuppressedPlayer(int teamCode) {
        return clubsWithSuppressedPlayers.contains(teamCode);
    }

    private static boolean isFinal(EventDto event) {
        return event.finished() && event.dataChecked();
    }
}
