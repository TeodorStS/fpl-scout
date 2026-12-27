package ie.teodor.fplscout.ingestion;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import ie.teodor.fplscout.domain.PlayerMatchStat;
import ie.teodor.fplscout.fplclient.FplClient;
import ie.teodor.fplscout.fplclient.dto.ElementDto;
import ie.teodor.fplscout.fplclient.dto.FixtureDto;
import ie.teodor.fplscout.fplclient.dto.GameweekLiveDto;
import ie.teodor.fplscout.fplclient.dto.MatchStatsDto;
import ie.teodor.fplscout.persistence.RawResponseDocument;
import ie.teodor.fplscout.persistence.RawResponseRepository;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/** Fetches match rows from FPL: one player's season, or everyone's gameweek. It stores no rows itself. */
@Component
public class GameweekLoader {

    private static final Logger log = LoggerFactory.getLogger(GameweekLoader.class);

    private final FplClient client;
    private final RawBodySanitiser sanitiser;
    private final SuppressedPlayerFilter filter;
    private final RawResponseRepository rawResponses;
    private final MatchStatMapper mapper;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    public GameweekLoader(FplClient client, RawBodySanitiser sanitiser, SuppressedPlayerFilter filter,
            RawResponseRepository rawResponses, MatchStatMapper mapper, JsonMapper jsonMapper, Clock clock) {
        this.client = client;
        this.sanitiser = sanitiser;
        this.filter = filter;
        this.rawResponses = rawResponses;
        this.mapper = mapper;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    /** One player's rows for these gameweeks, from {@code element-summary}. */
    List<PlayerMatchStat> loadPlayer(SeasonState state, ElementDto player, Set<Integer> gameweeks) {
        List<MatchStatsDto> history = client.fetchElementSummary(player.id()).history();
        if (history == null) {
            throw new ReferenceDataException("player " + player.id() + " has no history");
        }
        List<PlayerMatchStat> rows = new ArrayList<>();
        for (MatchStatsDto match : history) {
            if (match.fixture() == null || match.round() == null || match.wasHome() == null) {
                throw new ReferenceDataException("player " + player.id() + " has a match without fixture details");
            }
            if (gameweeks.contains(match.round())) {
                rows.add(mapper.map(state, player.code(), fixture(state, match.fixture()), match.wasHome(), match));
            }
        }
        return rows;
    }

    /**
     * Everyone's rows for one gameweek. A single call covers a normal gameweek. It adds a player's
     * matches together, though, so a player whose club played twice is fetched on his own. So is one
     * whose club today did not play in the match he is listed for, because he has moved since.
     */
    List<PlayerMatchStat> loadGameweek(SeasonState state, int gameweek) {
        Map<Integer, GameweekLiveDto.PlayerDto> live = new HashMap<>();
        fetchLive(state, gameweek).elements().forEach(player -> live.put(player.id(), player));
        long unknown = live.keySet().stream().filter(id -> !state.playerIds.contains(id)).count();
        if (unknown > 0) {
            log.warn("Gameweek {} has {} players who are not in the bootstrap copy; they are left out", gameweek,
                    unknown);
        }
        Map<Integer, Integer> matchesPerTeam = state.matchesPerTeam(gameweek);

        List<PlayerMatchStat> rows = new ArrayList<>();
        for (ElementDto player : state.players) {
            GameweekLiveDto.PlayerDto entry = live.get(player.id());
            if (entry == null || (entry.explain().isEmpty() && entry.stats().minutes() == 0)) {
                continue; // His club did not play, or he joined the game later.
            }
            FixtureDto only = entry.explain().size() == 1 ? fixture(state, entry.explain().get(0).fixture()) : null;
            boolean oneMatch = only != null && matchesPerTeam.getOrDefault(player.team(), 0) == 1
                    && (only.homeTeamId() == player.team() || only.awayTeamId() == player.team());
            if (oneMatch) {
                rows.add(mapper.map(state, player.code(), only, only.homeTeamId() == player.team(), entry.stats()));
            } else {
                rows.addAll(loadPlayer(state, player, Set.of(gameweek)));
            }
        }
        return rows;
    }

    /** From today's stored copy if there is one, so a retry does not call FPL for it again. */
    private GameweekLiveDto fetchLive(SeasonState state, int gameweek) {
        String endpoint = "event-live-" + gameweek;
        Instant now = clock.instant();
        Optional<RawResponseDocument> stored = rawResponses.findByEndpointAndFetchedOn(endpoint,
                now.atZone(ZoneOffset.UTC).toLocalDate().toString());
        byte[] body = stored.map(RawResponseDocument::body).orElseGet(() -> {
            byte[] fetched = filter.apply(sanitiser.sanitise(client.fetchRawGameweekLive(gameweek)),
                    state.season.id());
            rawResponses.insert(RawResponseDocument.of(endpoint, state.season.id(), gameweek, now, fetched));
            return fetched;
        });
        GameweekLiveDto live;
        try {
            live = jsonMapper.readValue(body, GameweekLiveDto.class);
        } catch (JacksonException e) {
            // Jackson messages can quote the body, so the cause is deliberately not attached.
            throw new ReferenceDataException(endpoint + " could not be parsed: " + e.getClass().getSimpleName());
        }
        if (live.elements() == null || live.elements().isEmpty()) {
            throw new ReferenceDataException(endpoint + " has no players");
        }
        return live;
    }

    private static FixtureDto fixture(SeasonState state, int id) {
        FixtureDto fixture = state.fixtures.get(id);
        if (fixture == null) {
            throw new ReferenceDataException("unknown fixture " + id);
        }
        return fixture;
    }
}
