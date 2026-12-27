package ie.teodor.fplscout.ingestion;

import static ie.teodor.fplscout.TestData.savedResponse;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import ie.teodor.fplscout.domain.Position;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

class ScoringRulesMapperTest {

    private final ScoringRulesMapper mapper = new ScoringRulesMapper();
    private final ObjectNode config = (ObjectNode) new JsonMapper()
            .readTree(savedResponse("bootstrap-static.json")).get("game_config");

    @Test
    void readsTheRulesFromTheSavedResponse() {
        assertThat(mapper.map(config)).hasValueSatisfying(rules -> {
            assertThat(rules.longPlay()).isEqualTo(2);
            assertThat(rules.shortPlay()).isEqualTo(1);
            assertThat(rules.goal()).containsEntry(Position.DEF, 6).containsEntry(Position.FWD, 4);
            assertThat(rules.assist()).isEqualTo(3);
            assertThat(rules.cleanSheet()).containsEntry(Position.GKP, 4).containsEntry(Position.FWD, 0);
            assertThat(rules.goalsConceded()).containsEntry(Position.DEF, -1).containsEntry(Position.MID, 0);
            assertThat(rules.save()).isEqualTo(1);
            assertThat(rules.yellowCard()).isEqualTo(-1);
            assertThat(rules.defensiveContribution()).containsEntry(Position.DEF, 2).containsEntry(Position.GKP, 0);
            assertThat(rules.defensiveThreshold()).containsEntry(Position.DEF, 10).containsEntry(Position.MID, 12);
        });
    }

    @Test
    void aMissingOrChangedRuleGivesNothingInsteadOfAWrongNumber() {
        ((ObjectNode) config.get("scoring")).put("assists", "three");

        assertThat(mapper.map(config)).isEmpty();
        assertThat(mapper.map(config.remove("scoring"))).isEmpty();
        assertThat(mapper.map(null)).isEmpty();
    }
}
