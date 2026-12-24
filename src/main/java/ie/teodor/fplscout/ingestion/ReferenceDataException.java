package ie.teodor.fplscout.ingestion;

/** FPL sent a row the mapper does not understand. Messages hold ids only, so they are safe to log. */
public class ReferenceDataException extends RuntimeException {

    public ReferenceDataException(String message) {
        super(message);
    }
}
