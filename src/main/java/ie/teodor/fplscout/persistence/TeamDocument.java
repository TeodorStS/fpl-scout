package ie.teodor.fplscout.persistence;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import ie.teodor.fplscout.domain.Team;

@Document("teams")
@CompoundIndex(name = "season_code_unique", def = "{'season': 1, 'code': 1}", unique = true)
public record TeamDocument(@Id String id, String season, int code, int fplId, String name, String shortName) {

    static TeamDocument of(Team team) {
        return new TeamDocument(null, team.season(), team.code(), team.fplId(), team.name(), team.shortName());
    }
}
