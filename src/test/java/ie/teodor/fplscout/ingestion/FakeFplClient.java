package ie.teodor.fplscout.ingestion;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import ie.teodor.fplscout.fplclient.FplClient;
import ie.teodor.fplscout.fplclient.FplClientException;
import ie.teodor.fplscout.fplclient.FplEndpoint;
import ie.teodor.fplscout.fplclient.dto.BootstrapDto;
import ie.teodor.fplscout.fplclient.dto.FixtureDto;

/** Hands out prepared bodies and records the calls. An endpoint without a body fails. */
class FakeFplClient implements FplClient {

    final Map<FplEndpoint, byte[]> bodies = new EnumMap<>(FplEndpoint.class);
    final List<FplEndpoint> calls = new ArrayList<>();

    @Override
    public byte[] fetchRaw(FplEndpoint endpoint) {
        calls.add(endpoint);
        byte[] body = bodies.get(endpoint);
        if (body == null) {
            throw new FplClientException(endpoint.id() + " failed: HTTP 503");
        }
        return body;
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
