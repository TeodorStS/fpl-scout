package ie.teodor.fplscout.api;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import ie.teodor.fplscout.persistence.GameweekDocument;
import ie.teodor.fplscout.persistence.SnapshotStore;
import ie.teodor.fplscout.persistence.SuppressedPlayers;
import ie.teodor.fplscout.scoring.ScoredPlayer;
import ie.teodor.fplscout.scoring.ScoutRun;

/** Answers from the newest stored list. Nothing is calculated here, so filters can't change a score. */
@Service
public class ScoutService {

    /** The daily copy is from about 09:00 UTC, so data older than this means that a day was missed. */
    private static final Duration FRESH_FOR = Duration.ofHours(30);

    private final CurrentList current;
    private final SnapshotStore snapshots;
    private final SuppressedPlayers suppressedPlayers;
    private final Clock clock;
    private final String contactEmail;

    ScoutService(CurrentList current, SnapshotStore snapshots, SuppressedPlayers suppressedPlayers, Clock clock,
            @Value("${fplscout.public-contact-email}") String contactEmail) {
        this.current = current;
        this.snapshots = snapshots;
        this.suppressedPlayers = suppressedPlayers;
        this.clock = clock;
        this.contactEmail = contactEmail.isBlank() ? null : contactEmail.strip();
    }

    ScoutResponse scout(ScoutFilter filter, int limit) {
        CurrentList.Entry list = current.get();
        List<ScoredPlayer> matching = visible(list.run()).stream().filter(filter::accepts).toList();
        List<Pick> picks = new ArrayList<>();
        for (ScoredPlayer player : matching.subList(0, Math.min(limit, matching.size()))) {
            picks.add(pick(picks.size() + 1, player, list.names()));
        }
        return new ScoutResponse(info(list.run()), matching.size(), picks);
    }

    PlayerResponse player(int code) {
        CurrentList.Entry list = current.get();
        List<ScoredPlayer> players = visible(list.run());
        ScoredPlayer player = players.stream().filter(candidate -> candidate.playerCode() == code).findFirst()
                // The same answer for unknown, unranked and suppressed players, so it gives nothing away.
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "This player is not in the current list"));
        int rank = players.stream().filter(other -> other.position() == player.position()).toList()
                .indexOf(player) + 1;
        return new PlayerResponse(info(list.run()), pick(rank, player, list.names()));
    }

    MetaResponse meta() {
        Instant now = clock.instant();
        Optional<GameweekDocument> next = snapshots.nextDeadline(now, now.plus(Duration.ofDays(120)));
        return new MetaResponse(info(current.get().run()), next.map(GameweekDocument::number).orElse(null),
                next.map(GameweekDocument::deadline).orElse(null), contactEmail);
    }

    /** An objection must work at once and not only after the next hourly clean-up. */
    private List<ScoredPlayer> visible(ScoutRun run) {
        Set<Integer> suppressed = suppressedPlayers.codes();
        return run.picks().stream().filter(player -> !suppressed.contains(player.playerCode())).toList();
    }

    private RunInfo info(ScoutRun run) {
        return RunInfo.of(run, run.dataAsOf().isBefore(clock.instant().minus(FRESH_FOR)));
    }

    private static Pick pick(int rank, ScoredPlayer player, Names names) {
        Map<String, Pick.Part> components = new LinkedHashMap<>();
        player.components().forEach((name, part) -> components.put(name,
                new Pick.Part(round(part.value(), 2), (int) part.percentile())));
        return new Pick(rank, names.player(player), BigDecimal.valueOf(player.priceTenths(), 1), player.ownershipPct(),
                round(player.score(), 2), round(player.projectedPoints(), 1), components, player.reason(),
                player.upcoming().stream().map(match -> new Pick.Match(match.gameweek(),
                        names.club(match.opponentCode()), match.home(), match.difficulty())).toList());
    }

    static BigDecimal round(double value, int digits) {
        return BigDecimal.valueOf(value).setScale(digits, RoundingMode.HALF_UP);
    }
}
