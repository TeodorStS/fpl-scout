package ie.teodor.fplscout.persistence;

import java.time.Instant;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import ie.teodor.fplscout.domain.Fixture;

@Document("fixtures")
@CompoundIndex(name = "season_fplId_unique", def = "{'season': 1, 'fplId': 1}", unique = true)
@CompoundIndex(name = "season_gameweek", def = "{'season': 1, 'gameweek': 1}")
public record FixtureDocument(
        @Id String id,
        String season,
        int fplId,
        Integer gameweek,
        Instant kickoff,
        int homeTeamCode,
        int awayTeamCode,
        int homeDifficulty,
        int awayDifficulty,
        boolean finished,
        Integer homeScore,
        Integer awayScore
) {

    static FixtureDocument of(Fixture fixture) {
        return new FixtureDocument(null, fixture.season(), fixture.fplId(), fixture.gameweek(), fixture.kickoff(),
                fixture.homeTeamCode(), fixture.awayTeamCode(), fixture.homeDifficulty(), fixture.awayDifficulty(),
                fixture.finished(), fixture.homeScore(), fixture.awayScore());
    }
}
