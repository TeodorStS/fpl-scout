package ie.teodor.fplscout.scoring;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

import ie.teodor.fplscout.domain.PlayerMatchStat;
import ie.teodor.fplscout.domain.PlayerSnapshot;
import ie.teodor.fplscout.domain.Position;
import ie.teodor.fplscout.domain.ScoringRules;

/** Stages 4 and 5: splits a club's expected goals among its players and turns everything into FPL points. */
public class PointsModel {

    /** FPL's own numbers of saves for a point, and the assists per goal of a season without matches yet. */
    private static final int SAVES_PER_POINT = 3;
    private static final double DEFAULT_ASSISTS_PER_GOAL = 0.85;
    private static final double ASSIST_PRIOR_GOALS = 50;

    private final ModelParameters parameters;

    public PointsModel(ModelParameters parameters) {
        this.parameters = parameters;
    }

    /** Projects every player's next matches. */
    public List<PlayerProjection> project(GameweekView view, int matchCount) {
        TeamRatings ratings = new TeamStrengthModel(parameters).fit(view.teamMatches(), view.season(), view.asOf());
        MinutesModel minutesModel = new MinutesModel(parameters, view);
        RateModel rateModel = new RateModel(parameters, view);
        double assistsPerGoal = assistsPerGoal(view);

        List<PlayerProjection> projections = new ArrayList<>();
        Map<Integer, List<PlayerSnapshot>> clubs = view.players().stream()
                .collect(Collectors.groupingBy(PlayerSnapshot::teamCode, TreeMap::new, Collectors.toList()));
        clubs.forEach((team, players) -> {
            List<Member> squad = players.stream().map(player -> new Member(player, minutesModel.whenFit(player),
                    minutesModel.consideredMatches(player).size(), rateModel.ratesOf(player))).toList();
            for (UpcomingMatch match : view.upcomingMatches(team, matchCount)) {
                projectMatch(view.rules(), ratings, minutesModel, assistsPerGoal, team, squad, match);
            }
            squad.forEach(member -> projections.add(new PlayerProjection(member.player, member.whenFit,
                    member.matchesConsidered, member.rates, List.copyOf(member.matches))));
        });
        return projections;
    }

    private void projectMatch(ScoringRules rules, TeamRatings ratings, MinutesModel minutesModel,
            double assistsPerGoal, int team, List<Member> squad, UpcomingMatch match) {
        double teamGoals = ratings.expectedGoals(team, match.opponentCode(), match.home());
        double opponentGoals = ratings.expectedGoals(match.opponentCode(), team, !match.home());
        double fixture = ratings.expectedGoals(TeamRatings.AVERAGE, match.opponentCode(), match.home()) / ratings.averageGoals();
        Difficulty difficulty =
                ratings.difficulty(match.opponentCode(), match.home(), parameters.clearDifference());
        double usualOpponentGoals = ratings.usualOpponentGoals(team);

        List<MinutesEstimate> minutes = squad.stream().map(member -> member.whenFit.times(
                minutesModel.availability(member.player, match.gameweek()))).toList();
        double squadXg = 0;
        double squadXa = 0;
        for (int i = 0; i < squad.size(); i++) {
            squadXg += squad.get(i).rates.xG() * minutes.get(i).minutes() / 90;
            squadXa += squad.get(i).rates.xA() * minutes.get(i).minutes() / 90;
        }
        // Scaled, so that the players' goals add up to what the club is expected to score.
        double playersGoals = teamGoals * (1 - parameters.ownGoalShare());
        double goalScale = squadXg == 0 ? 0 : playersGoals / squadXg;
        double assistScale = squadXa == 0 ? 0 : playersGoals * assistsPerGoal / squadXa;
        for (int i = 0; i < squad.size(); i++) {
            Member member = squad.get(i);
            MinutesEstimate time = minutes.get(i);
            double goals = goalScale * member.rates.xG() * time.minutes() / 90;
            double assists = assistScale * member.rates.xA() * time.minutes() / 90;
            double cleanSheet = Poisson.exactly(0, opponentGoals);
            Position position = member.player.position();
            double bonus = bonusPoints(position, time, member.rates, goals, assists, cleanSheet);
            double points = parameters.corrected(position, time.plays(), points(rules, position, time,
                    member.rates, goals, assists, opponentGoals, opponentGoals / usualOpponentGoals) + bonus);
            member.matches.add(new MatchProjection(match, difficulty, teamGoals, opponentGoals, fixture,
                    cleanSheet, time, goals, assists,
                    defensivePoints(rules, position, time, member.rates), bonus, points));
        }
    }

    /**
     * Everything except the bonus.
     *
     * @param pressure how much more than usual the opponent is expected to create, which means more saves
     */
    static double points(ScoringRules rules, Position position, MinutesEstimate time, PlayerRates rates,
            double goals, double assists, double opponentGoals, double pressure) {
        double nineties = time.minutes() / 90;
        double onPitch = time.minutesWhenPlaying() / 90;
        double appearance = rules.shortPlay() * time.plays()
                + (rules.longPlay() - rules.shortPlay()) * time.reaches60();
        double attack = rules.goal().get(position) * goals + rules.assist() * assists;
        double cleanSheet = rules.cleanSheet().get(position) * time.reaches60() * Poisson.exactly(0, opponentGoals);
        // A player only answers for the goals that fall while they are on the pitch.
        double conceded = rules.goalsConceded().get(position) * time.plays()
                * Poisson.expectedPairs(opponentGoals * onPitch);
        double saves = rules.save() * rates.saves() * nineties * pressure / SAVES_PER_POINT;
        double cards = rules.yellowCard() * rates.yellowCards() * nineties;
        return appearance + attack + cleanSheet + conceded + saves
                + defensivePoints(rules, position, time, rates) + cards;
    }

    private static double defensivePoints(ScoringRules rules, Position position, MinutesEstimate time,
            PlayerRates rates) {
        Integer threshold = rules.defensiveThreshold().get(position);
        return threshold == null ? 0 : rules.defensiveContribution().get(position) * time.plays()
                * Poisson.atLeast(threshold, rates.defensiveActions() * time.minutesWhenPlaying() / 90);
    }

    /** From what usually earns a bonus, or from the player's own bonus so far while there are no weights. */
    private double bonusPoints(Position position, MinutesEstimate time, PlayerRates rates, double goals,
            double assists, double cleanSheet) {
        BonusWeights weights = parameters.bonusWeights().get(position);
        return weights == null ? rates.bonus() * time.minutes() / 90
                : weights.bonus(time.minutes() / 90, goals, assists, cleanSheet * time.reaches60());
    }

    private static double assistsPerGoal(GameweekView view) {
        double goals = ASSIST_PRIOR_GOALS;
        double assists = ASSIST_PRIOR_GOALS * DEFAULT_ASSISTS_PER_GOAL;
        for (PlayerSnapshot player : view.players()) {
            for (PlayerMatchStat match : view.matchesOf(player.playerCode())) {
                goals += match.goals();
                assists += match.assists();
            }
        }
        return Math.min(1, assists / goals);
    }

    /** One player while the club's matches are worked out one after the other. */
    private record Member(PlayerSnapshot player, MinutesEstimate whenFit, int matchesConsidered,
            PlayerRates rates, List<MatchProjection> matches) {

        Member(PlayerSnapshot player, MinutesEstimate whenFit, int matchesConsidered, PlayerRates rates) {
            this(player, whenFit, matchesConsidered, rates, new ArrayList<>());
        }
    }
}
