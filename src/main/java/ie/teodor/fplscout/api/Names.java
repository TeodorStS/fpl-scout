package ie.teodor.fplscout.api;

import java.util.HashMap;
import java.util.Map;

import ie.teodor.fplscout.api.Pick.Club;
import ie.teodor.fplscout.api.Pick.PlayerInfo;
import ie.teodor.fplscout.persistence.ReferenceStore;
import ie.teodor.fplscout.scoring.ScoredPlayer;

/** The names of one season's players and clubs. The lists hold only codes. */
record Names(Map<Integer, String> players, Map<Integer, Club> clubs) {

    static Names of(ReferenceStore references, String season) {
        Map<Integer, Club> clubs = new HashMap<>();
        references.teams(season).forEach(team -> clubs.put(team.code(), new Club(team.name(), team.shortName())));
        return new Names(references.playerNames(season), clubs);
    }

    Club club(int code) {
        return clubs.getOrDefault(code, new Club("Unknown", "???"));
    }

    PlayerInfo player(ScoredPlayer player) {
        return new PlayerInfo(player.playerCode(), players.getOrDefault(player.playerCode(), "Unknown"),
                club(player.teamCode()), player.position());
    }
}
