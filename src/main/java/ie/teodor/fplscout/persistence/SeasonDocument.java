package ie.teodor.fplscout.persistence;

import java.time.Instant;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import ie.teodor.fplscout.domain.Season;

@Document("seasons")
public record SeasonDocument(@Id String id, Instant gw1Deadline, Season.Status status) {

    static SeasonDocument of(Season season) {
        return new SeasonDocument(season.id(), season.gw1Deadline(), season.status());
    }
}
