package ie.teodor.fplscout.fplclient;

/** The FPL endpoints the daily archive reads. */
public enum FplEndpoint {

    BOOTSTRAP("bootstrap-static"),
    FIXTURES("fixtures");

    private final String id;

    FplEndpoint(String id) {
        this.id = id;
    }

    /** The path below the API base URL, and the name stored in {@code raw_responses.endpoint}. */
    public String id() {
        return id;
    }
}
