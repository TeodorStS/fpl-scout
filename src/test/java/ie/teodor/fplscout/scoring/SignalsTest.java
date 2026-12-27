package ie.teodor.fplscout.scoring;

import static ie.teodor.fplscout.scoring.Football.PARAMETERS;
import static ie.teodor.fplscout.scoring.Football.RULES;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalDouble;

import org.junit.jupiter.api.Test;

import ie.teodor.fplscout.domain.PlayerSnapshot;
import ie.teodor.fplscout.domain.Position;

class SignalsTest {

    private final Football season = Football.season();
    private final Normaliser normaliser = new Normaliser();

    private List<PlayerProjection> players;
    private Signals signals;

    @Test
    void oneShortMatchWithAHugeXgDoesNotBeatASteadyStarter() {
        PlayerSnapshot lucky = season.player(900, 1, Position.MID, 55);
        season.played(lucky, 17, false, 0, 0, 0);
        season.played(lucky, 18, false, 0, 0, 0);
        season.played(lucky, 19, false, 20, 1.2, 0);
        load();

        assertThat(value("projectedPoints", 900)).isPresent();
        assertThat(value("projectedPoints", 900).getAsDouble())
                .isLessThan(value("projectedPoints", 105).getAsDouble() / 2);
    }

    @Test
    void tooLittleDataIsEmptyAndNotZero() {
        season.player(900, 1, Position.MID, 55);
        PlayerSnapshot oneMatch = season.player(901, 1, Position.MID, 55);
        season.played(oneMatch, 19, true, 90, 0.5, 0.5);
        load();

        for (String name : List.of("projectedPoints", "value", "minutesSecurity", "attackPer90")) {
            assertThat(value(name, 900)).as(name).isEmpty();
            assertThat(value(name, 901)).as(name).isEmpty();
            assertThat(value(name, 105)).as(name).isPresent();
        }
        assertThat(normaliser.normalise(signal("value"), players, signals::isLikelyStarter)).doesNotContainKey(900);
    }

    @Test
    void aClubWithoutMatchesHasNoProjection() {
        season.planned.removeIf(match -> match.homeTeamCode() == 1 || match.awayTeamCode() == 1);
        load();

        assertThat(value("projectedPoints", 105)).isEmpty();
        assertThat(value("fixtureMultiplier", 105)).isEmpty();
    }

    @Test
    void valueComparesWithTheTypicalPlayerOfThatPrice() {
        load();
        List<PlayerProjection> starters = players.stream().filter(signals::isLikelyStarter)
                .filter(player -> player.player().position() == Position.MID).toList();
        assertThat(starters.size()).isGreaterThan(10);

        long better = starters.stream().map(signal("value")::compute)
                .filter(value -> value.isPresent() && value.getAsDouble() > 0).count();

        assertThat(better).isBetween(starters.size() / 4L, starters.size() * 3L / 4);
    }

    @Test
    void momentumIsNetTransfersByOwnership() {
        load();

        // 300 in, 100 out, owned by 9 percent.
        assertThat(value("momentum", 105)).hasValue(20);
    }

    @Test
    void theComparisonGroupAveragesZeroInEveryPosition() {
        load();

        for (Signal signal : signals.all()) {
            Map<Integer, Double> scores = normaliser.normalise(signal, players, signals::isLikelyStarter);
            for (Position position : Position.values()) {
                double mean = players.stream().filter(signals::isLikelyStarter)
                        .filter(player -> player.player().position() == position)
                        .map(player -> scores.get(player.player().playerCode()))
                        .filter(Objects::nonNull)
                        .mapToDouble(Double::doubleValue).average().orElse(0);
                assertThat(mean).as("%s of %s", signal.name(), position).isCloseTo(0, within(0.05));
            }
            assertThat(scores.values()).allSatisfy(score -> assertThat(score).isBetween(-3.0, 3.0));
        }
    }

    @Test
    void anExtremeValueIsCutOffAtThree() {
        load();
        Signal codeOnly = new Signal() {
            @Override
            public String name() {
                return "test";
            }

            @Override
            public OptionalDouble compute(PlayerProjection player) {
                return OptionalDouble.of(player.player().playerCode() == 105 ? 1000 : player.player().playerCode() % 7);
            }
        };

        assertThat(normaliser.normalise(codeOnly, players, player -> player.player().playerCode() != 105))
                .containsEntry(105, 3.0);
    }

    private void load() {
        players = new PointsModel(PARAMETERS).project(season.view(), 4);
        signals = new Signals(PARAMETERS, RULES, players);
    }

    private Signal signal(String name) {
        return signals.all().stream().filter(signal -> signal.name().equals(name)).findFirst().orElseThrow();
    }

    private OptionalDouble value(String name, int code) {
        return signal(name).compute(players.stream()
                .filter(player -> player.player().playerCode() == code).findFirst().orElseThrow());
    }
}
