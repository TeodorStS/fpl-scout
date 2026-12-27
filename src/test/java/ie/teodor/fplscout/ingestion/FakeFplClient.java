package ie.teodor.fplscout.ingestion;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import ie.teodor.fplscout.fplclient.FplClient;
import ie.teodor.fplscout.fplclient.FplClientException;
import ie.teodor.fplscout.fplclient.FplEndpoint;
import ie.teodor.fplscout.fplclient.dto.BootstrapDto;
import ie.teodor.fplscout.fplclient.dto.ElementSummaryDto;
import ie.teodor.fplscout.fplclient.dto.FixtureDto;

/** Hands out prepared bodies and records the calls. An endpoint without a body fails. */
class FakeFplClient implements FplClient {

    final Map<FplEndpoint, byte[]> bodies = new EnumMap<>(FplEndpoint.class);
    final List<FplEndpoint> calls = new ArrayList<>();

    /** By FPL player id and by gameweek. A missing one fails too. */
    final Map<Integer, ElementSummaryDto> summaries = new HashMap<>();
    final Map<Integer, byte[]> live = new HashMap<>();
    final List<Integer> summaryCalls = new ArrayList<>();
    final List<Integer> liveCalls = new ArrayList<>();

    /** Runs with every call, for example to let time pass. */
    Runnable onCall = () -> { };

    @Override
    public byte[] fetchRaw(FplEndpoint endpoint) {
        onCall.run();
        calls.add(endpoint);
        byte[] body = bodies.get(endpoint);
        if (body == null) {
            throw new FplClientException(endpoint.id() + " failed: HTTP 503");
        }
        return body;
    }

    @Override
    public ElementSummaryDto fetchElementSummary(int fplPlayerId) {
        summaryCalls.add(fplPlayerId);
        return found(summaries.get(fplPlayerId), "element-summary/" + fplPlayerId);
    }

    @Override
    public byte[] fetchRawGameweekLive(int gameweek) {
        liveCalls.add(gameweek);
        return found(live.get(gameweek), "event/" + gameweek + "/live");
    }

    private static <T> T found(T reply, String path) {
        if (reply == null) {
            throw new FplClientException(path + " failed: HTTP 503");
        }
        return reply;
    }

    @Override
    public BootstrapDto fetchBootstrap() {
        throw new UnsupportedOperationException();
    }

    @Override
    public List<FixtureDto> fetchFixtures() {
        throw new UnsupportedOperationException();
    }
}
