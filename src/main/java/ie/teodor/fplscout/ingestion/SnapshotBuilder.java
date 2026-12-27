package ie.teodor.fplscout.ingestion;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Component;

import ie.teodor.fplscout.domain.FixtureSnapshot;
import ie.teodor.fplscout.domain.FixtureSnapshot.PlannedMatch;
import ie.teodor.fplscout.domain.GameweekSnapshot;
import ie.teodor.fplscout.domain.Player;
import ie.teodor.fplscout.domain.PlayerSnapshot;
import ie.teodor.fplscout.domain.ReferenceData;
import ie.teodor.fplscout.domain.Season;
import ie.teodor.fplscout.domain.SnapshotSource;
import ie.teodor.fplscout.fplclient.dto.BootstrapDto;
import ie.teodor.fplscout.fplclient.dto.ElementDto;
import ie.teodor.fplscout.fplclient.dto.EventDto;
import ie.teodor.fplscout.fplclient.dto.FixtureDto;

/** Turns FPL's bodies into the snapshot of the next gameweek. */
@Component
public class SnapshotBuilder {

    static final Duration CAPTURE_WINDOW = Duration.ofMinutes(60);

    /** Raise it when a field is added or changes its meaning, so old rows can be told apart. */
    private static final int SCHEMA_VERSION = 1;

    private final ReferenceMapper referenceMapper;

    public SnapshotBuilder(ReferenceMapper referenceMapper) {
        this.referenceMapper = referenceMapper;
    }

    /** @throws ReferenceDataException if the bodies are not from before this gameweek's deadline */
    GameweekSnapshot build(Season season, int gameweek, Instant capturedAt, BootstrapDto bootstrap,
            List<FixtureDto> fixtures) {
        EventDto event = bootstrap.events().stream().filter(candidate -> candidate.id() == gameweek).findFirst()
                .orElseThrow(() -> new ReferenceDataException("there is no gameweek " + gameweek));
        // FPL's flag is checked as well as the time, because it changes the numbers when it changes the flag.
        if (!event.isNext() || !capturedAt.isBefore(event.deadlineTime())) {
            throw new ReferenceDataException("the deadline of gameweek " + gameweek + " has passed");
        }
        SnapshotSource source = capturedAt.isBefore(event.deadlineTime().minus(CAPTURE_WINDOW))
                ? SnapshotSource.DAILY : SnapshotSource.DEADLINE;
        ReferenceData reference = referenceMapper.map(season, bootstrap, fixtures);
        List<PlayerSnapshot> players = new ArrayList<>();
        for (int i = 0; i < reference.players().size(); i++) {
            // The mapper keeps the order, so both lists describe the same player at the same place.
            players.add(player(gameweek, event.deadlineTime(), capturedAt, source, reference.players().get(i),
                    bootstrap.elements().get(i)));
        }
        List<PlannedMatch> matches = reference.fixtures().stream().filter(fixture -> !fixture.finished())
                .map(fixture -> new PlannedMatch(fixture.fplId(), fixture.gameweek(), fixture.kickoff(),
                        fixture.homeTeamCode(), fixture.awayTeamCode()))
                .toList();
        return new GameweekSnapshot(new FixtureSnapshot(season.id(), gameweek, event.deadlineTime(), capturedAt,
                source, matches), players);
    }

    private static PlayerSnapshot player(int gameweek, Instant deadline, Instant capturedAt, SnapshotSource source,
            Player player, ElementDto element) {
        String row = "player " + player.fplId();
        if (element.status() == null || element.selectedByPercent() == null) {
            throw new ReferenceDataException(row + " has no status or ownership");
        }
        return new PlayerSnapshot(player.season(), gameweek, deadline, capturedAt, source, player.code(),
                player.teamCode(), player.position(), element.nowCost(), number(element.selectedByPercent(), row),
                element.status(), element.chanceOfPlayingThisRound(), element.chanceOfPlayingNextRound(),
                element.transfersInEvent(), element.transfersOutEvent(), element.costChangeEvent(),
                element.penaltiesOrder(), element.directFreekicksOrder(), element.cornersAndIndirectFreekicksOrder(),
                element.epNext() == null ? null : number(element.epNext(), row), SCHEMA_VERSION);
    }

    private static double number(String text, String row) {
        try {
            return Double.parseDouble(text);
        } catch (NumberFormatException e) {
            // The text itself is left out, because this message is logged.
            throw new ReferenceDataException(row + " has an unreadable number");
        }
    }
}
