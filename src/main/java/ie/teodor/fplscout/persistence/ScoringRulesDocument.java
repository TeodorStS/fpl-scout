package ie.teodor.fplscout.persistence;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import ie.teodor.fplscout.domain.ScoringRules;

@Document("scoring_rules")
public record ScoringRulesDocument(@Id String season, ScoringRules rules) {
}
