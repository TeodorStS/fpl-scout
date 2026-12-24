package ie.teodor.fplscout.persistence;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import ie.teodor.fplscout.domain.Player;
import ie.teodor.fplscout.domain.Position;

@Document("players")
@CompoundIndex(name = "season_code_unique", def = "{'season': 1, 'code': 1}", unique = true)
@CompoundIndex(name = "season_fplId", def = "{'season': 1, 'fplId': 1}")
public record PlayerDocument(@Id String id, String season, int code, int fplId, String webName, int teamCode,
        Position position) {

    static PlayerDocument of(Player player) {
        return new PlayerDocument(null, player.season(), player.code(), player.fplId(), player.webName(),
                player.teamCode(), player.position());
    }
}
