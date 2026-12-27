package ie.teodor.fplscout.persistence;

import java.time.Instant;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import ie.teodor.fplscout.domain.Gameweek;

@Document("gameweeks")
@CompoundIndex(name = "season_number_unique", def = "{'season': 1, 'number': 1}", unique = true)
public record GameweekDocument(@Id String id, String season, int number, Instant deadline, boolean finished,
        boolean dataChecked) {

    static GameweekDocument of(Gameweek gameweek) {
        return new GameweekDocument(null, gameweek.season(), gameweek.number(), gameweek.deadline(),
                gameweek.finished(), gameweek.dataChecked());
    }
}
