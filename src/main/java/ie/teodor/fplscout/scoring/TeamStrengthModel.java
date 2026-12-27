package ie.teodor.fplscout.scoring;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.stream.Stream;

import ie.teodor.fplscout.domain.TeamMatchStat;

/**
 * Stage 1: rates every club's attack and defence. A club's attack is what it created divided by what an
 * average club would have created against the same opponents, and the defence works the same way. Each
 * rating depends on the others, so both are worked out in turns until they stop changing.
 */
public class TeamStrengthModel {

    private static final int MAX_ROUNDS = 500;
    private static final double SETTLED = 1e-9;

    private final ModelParameters parameters;

    public TeamStrengthModel(ModelParameters parameters) {
        this.parameters = parameters;
    }

    /** @param season the current one; matches of the season before count less */
    public TeamRatings fit(List<TeamMatchStat> matches, String season, Instant asOf) {
        List<Observation> observations = matches.stream().map(match -> observe(match, season, asOf)).toList();
        Map<Integer, Double> attack = new HashMap<>();
        Map<Integer, Double> defence = new HashMap<>();
        // Sorted, so that adding up gives the same rounding every time.
        for (int team : new TreeSet<>(matches.stream()
                .flatMap(match -> Stream.of(match.teamCode(), match.opponentCode())).toList())) {
            attack.put(team, 1.0);
            defence.put(team, 1.0);
        }
        double average = parameters.defaultTeamGoals();
        double homeFactor = parameters.defaultHomeFactor();

        for (int round = 0; round < MAX_ROUNDS; round++) {
            double before = average;
            double beforeHome = homeFactor;
            double change = update(attack, observations, average, homeFactor, defence, true);
            change = Math.max(change, update(defence, observations, average, homeFactor, attack, false));
            average = average(observations, attack, defence, homeFactor);
            homeFactor = homeFactor(observations, attack, defence, average);
            change = Math.max(change, Math.max(Math.abs(average - before), Math.abs(homeFactor - beforeHome)));
            if (change < SETTLED) {
                break;
            }
        }
        return new TeamRatings(average, homeFactor, attack, defence);
    }

    private Observation observe(TeamMatchStat match, String season, Instant asOf) {
        // Without every player's xG the sum is too low, so only the goals can be used.
        double created = match.complete()
                ? parameters.xgShare() * match.xGFor() + (1 - parameters.xgShare()) * match.goalsFor()
                : match.goalsFor();
        double daysAgo = Duration.between(match.kickoff(), asOf).toHours() / 24.0;
        return new Observation(match.teamCode(), match.opponentCode(), match.wasHome(), created,
                parameters.weight(daysAgo, match.season().equals(season)));
    }

    /** One round for all attacks or all defences. Returns the largest change. */
    private double update(Map<Integer, Double> ratings, List<Observation> observations, double average,
            double homeFactor, Map<Integer, Double> others, boolean attack) {
        Map<Integer, Double> created = new HashMap<>();
        Map<Integer, Double> normal = new HashMap<>();
        double prior = parameters.teamPriorMatches() * average;
        for (Observation match : observations) {
            int team = attack ? match.team : match.opponent;
            int other = attack ? match.opponent : match.team;
            created.merge(team, match.weight * match.created, Double::sum);
            normal.merge(team, match.weight * average * match.home(homeFactor) * others.get(other), Double::sum);
        }
        Map<Integer, Double> updated = new HashMap<>();
        ratings.keySet().forEach(team -> updated.put(team,
                (created.getOrDefault(team, 0.0) + prior) / (normal.getOrDefault(team, 0.0) + prior)));
        // Doubling every attack and halving every defence would fit equally well, so the mean is kept at 1.
        double mean = updated.values().stream().mapToDouble(Double::doubleValue).average().orElse(1);
        double change = 0;
        for (Map.Entry<Integer, Double> team : updated.entrySet()) {
            double rating = team.getValue() / mean;
            change = Math.max(change, Math.abs(rating - ratings.put(team.getKey(), rating)));
        }
        return change;
    }

    private double average(List<Observation> observations, Map<Integer, Double> attack,
            Map<Integer, Double> defence, double homeFactor) {
        double created = parameters.leaguePriorMatches() * parameters.defaultTeamGoals();
        double normal = parameters.leaguePriorMatches();
        for (Observation match : observations) {
            created += match.weight * match.created;
            normal += match.weight * match.home(homeFactor) * attack.get(match.team) * defence.get(match.opponent);
        }
        return created / normal;
    }

    private double homeFactor(List<Observation> observations, Map<Integer, Double> attack,
            Map<Integer, Double> defence, double average) {
        double prior = parameters.leaguePriorMatches() * average;
        double created = prior * parameters.defaultHomeFactor();
        double normal = prior;
        for (Observation match : observations) {
            if (match.home) {
                created += match.weight * match.created;
                normal += match.weight * average * attack.get(match.team) * defence.get(match.opponent);
            }
        }
        return created / normal;
    }

    /** What one club created in one match. */
    private record Observation(int team, int opponent, boolean home, double created, double weight) {

        double home(double homeFactor) {
            return home ? homeFactor : 1;
        }
    }
}
