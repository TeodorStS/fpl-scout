package ie.teodor.fplscout.scoring;

/** What a player does in 90 minutes. */
public record PlayerRates(double xG, double xA, double saves, double yellowCards, double defensiveActions,
        double bonus) {
}
