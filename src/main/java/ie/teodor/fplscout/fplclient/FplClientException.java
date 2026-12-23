package ie.teodor.fplscout.fplclient;

/** A failed FPL call. Messages name the endpoint and status, never the response body. */
public class FplClientException extends RuntimeException {

    public FplClientException(String message) {
        super(message);
    }
}
