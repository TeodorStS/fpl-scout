package ie.teodor.fplscout.scoring;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import ie.teodor.fplscout.domain.PlayerMatchStat;
import ie.teodor.fplscout.domain.PlayerSnapshot;
import ie.teodor.fplscout.domain.Position;

/**
 * Stage 2: how much a player will play. The chance of starting comes from the last matches, the newest
 * counting most. A match missed through injury or suspension is not held against the player, as far as an
 * earlier snapshot shows it.
 */
public class MinutesModel {

    /** Below this chance of playing, a missed match counts as an absence and not as being left out. */
    private static final int DOUBTFUL = 75;

    private final ModelParameters parameters;
    private final GameweekView view;
    private final Map<Position, Habits> averages = new EnumMap<>(Position.class);

    public MinutesModel(ModelParameters parameters, GameweekView view) {
        this.parameters = parameters;
        this.view = view;
        Map<Position, List<PlayerSnapshot>> byPosition =
                view.players().stream().collect(Collectors.groupingBy(PlayerSnapshot::position));
        for (Position position : Position.values()) {
            averages.put(position, Habits.of(byPosition.getOrDefault(position, List.of()).stream()
                    .flatMap(player -> view.matchesOf(player.playerCode()).stream())
                    .filter(match -> match.season().equals(view.season())).toList()));
        }
    }

    /** The estimate for a fully fit player. */
    public MinutesEstimate whenFit(PlayerSnapshot player) {
        List<PlayerMatchStat> recent = consideredMatches(player).stream().limit(parameters.startMatches()).toList();
        Habits average = averages.get(player.position());
        double started = parameters.startPrior() * average.startShare();
        double possible = parameters.startPrior();
        double weight = 1;
        for (PlayerMatchStat match : recent) {
            weight *= parameters.startDecay();
            started += match.started() ? weight : 0;
            possible += weight;
        }
        double starts = started / possible;

        Habits own = Habits.of(recent);
        double prior = parameters.minutesPrior();
        double reaches60 = blend(own.starts, own.startsReaching60, average.reach60Share(), prior);
        double minutesStarting = blend(own.starts, own.minutesStarting, average.minutesPerStart(), prior);
        double comesOn = blend(own.benched, own.substituteAppearances, average.comeOnShare(), prior);
        double minutesAsSubstitute = blend(own.substituteAppearances, own.minutesAsSubstitute,
                average.minutesPerSubstitute(), prior);
        return new MinutesEstimate(starts, starts + (1 - starts) * comesOn, starts * reaches60,
                starts * minutesStarting + (1 - starts) * comesOn * minutesAsSubstitute);
    }

    /** The chance that the player is fit for a match in this gameweek, going by today's status. */
    public double availability(PlayerSnapshot player, int gameweek) {
        double now = chance(player) / 100.0;
        if (player.status().equals("u")) {
            return 0; // Has left the club or is not part of the squad, which time does not heal.
        }
        // A match that was moved can still carry the number of an earlier gameweek.
        int gameweeksAway = Math.max(0, gameweek - view.gameweek());
        return 1 - (1 - now) * Math.pow(parameters.doubtFade(), gameweeksAway);
    }

    /**
     * The matches that say something about the player's place in the team, newest first. Only from this season,
     * because a summer changes who starts.
     */
    public List<PlayerMatchStat> consideredMatches(PlayerSnapshot player) {
        // The number of a gameweek comes back every season, so both sides must be from this one.
        Set<Integer> absentIn = view.earlierSnapshotsOf(player.playerCode()).stream()
                .filter(snapshot -> snapshot.season().equals(view.season()) && chance(snapshot) < DOUBTFUL)
                .map(PlayerSnapshot::gameweek).collect(Collectors.toSet());
        return view.matchesOf(player.playerCode()).stream()
                .filter(match -> match.season().equals(view.season()))
                .filter(match -> match.minutes() > 0 || !absentIn.contains(match.gameweek())).toList();
    }

    private static int chance(PlayerSnapshot player) {
        if (player.chanceNextGameweek() != null) {
            return player.chanceNextGameweek();
        }
        return player.status().equals("a") || player.status().equals("d") ? 100 : 0;
    }

    /** The player's own average, pulled towards the average of the position while there is little to go on. */
    private static double blend(double count, double total, double average, double prior) {
        return (total + prior * average) / (count + prior);
    }

    /** What a list of matches says about playing time. */
    private record Habits(int matches, int starts, int startsReaching60, int minutesStarting, int benched,
            int substituteAppearances, int minutesAsSubstitute) {

        static Habits of(List<PlayerMatchStat> matches) {
            List<PlayerMatchStat> started = matches.stream().filter(PlayerMatchStat::started).toList();
            List<PlayerMatchStat> cameOn =
                    matches.stream().filter(match -> !match.started() && match.minutes() > 0).toList();
            return new Habits(matches.size(), started.size(),
                    (int) started.stream().filter(match -> match.minutes() >= 60).count(), minutes(started),
                    matches.size() - started.size(), cameOn.size(), minutes(cameOn));
        }

        double startShare() {
            return share(starts, matches, 0.3);
        }

        double reach60Share() {
            return share(startsReaching60, starts, 0.85);
        }

        double minutesPerStart() {
            return share(minutesStarting, starts, 80);
        }

        double comeOnShare() {
            return share(substituteAppearances, benched, 0.3);
        }

        double minutesPerSubstitute() {
            return share(minutesAsSubstitute, substituteAppearances, 20);
        }

        /** The last value is a rough guess for a season without any matches yet. */
        private static double share(double part, double whole, double withoutMatches) {
            return whole == 0 ? withoutMatches : part / whole;
        }

        private static int minutes(List<PlayerMatchStat> matches) {
            return matches.stream().mapToInt(PlayerMatchStat::minutes).sum();
        }
    }
}
