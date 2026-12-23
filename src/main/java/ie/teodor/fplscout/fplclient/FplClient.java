package ie.teodor.fplscout.fplclient;

import java.util.List;

import ie.teodor.fplscout.fplclient.dto.BootstrapDto;
import ie.teodor.fplscout.fplclient.dto.FixtureDto;

/** Reads the FPL API. Every method throws {@link FplClientException} when the call fails. */
public interface FplClient {

    BootstrapDto fetchBootstrap();

    List<FixtureDto> fetchFixtures();

    /**
     * The body exactly as FPL sent it, for the raw archive. It still contains banned fields such as
     * {@code news}, so it must go through the sanitiser before it is stored, logged or served.
     */
    byte[] fetchRaw(FplEndpoint endpoint);
}
