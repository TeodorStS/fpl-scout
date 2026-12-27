package ie.teodor.fplscout.backtest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ie.teodor.fplscout.domain.PlayerMatchStat;
import ie.teodor.fplscout.domain.PlayerSnapshot;
import ie.teodor.fplscout.domain.Position;

/** Two clubs, three players and one manager in files with the archive's columns. */
class ArchiveReaderTest {

    private static final String HEADER = "name,position,team,xP,element,fixture,GW,was_home,minutes,starts,goals_scored,"
            + "assists,expected_goals,expected_assists,expected_goals_conceded,clean_sheets,goals_conceded,own_goals,"
            + "penalties_saved,penalties_missed,yellow_cards,red_cards,saves,bonus,bps,influence,creativity,threat,"
            + "total_points,value,selected,transfers_in,transfers_out\n";
    private static final String KEEPER = row("GK", 1, true, 90, 0, 45, 30);
    private static final String STRIKER = row("FWD", 2, false, 80, 1, 102, 60);
    private static final String MANAGER = row("AM", 9, true, 0, 0, 10, 5);

    @TempDir
    Path archive;

    @BeforeEach
    void files() throws IOException {
        write("teams.csv", "code,id,name\n3,1,Arsenal\n11,2,Everton\n");
        write("players_raw.csv", "id,news,code,photo\n1,\"Knee, \"\"bad\"\"\nand sore\",501,a.jpg\n2,,502,b.jpg\n3,,503,c.jpg\n9,,509,d.jpg\n");
        write("fixtures.csv", "id,event,kickoff_time,team_h,team_a,team_h_score,team_a_score,finished,stats\n"
                + "7,1,2024-08-17T14:00:00Z,1,2,0,1,True,\"[{'a': 1, 'b': 2}]\"\n");
        write("gws/merged_gw.csv", HEADER + KEEPER + STRIKER + MANAGER);
    }

    @Test
    void turnsIdsIntoCodesAndTakesTheClubFromTheMatch() {
        ArchiveSeason season = read(Set.of());

        assertThat(season.playerMatches()).extracting(PlayerMatchStat::playerCode).containsExactly(501, 502);
        PlayerMatchStat striker = season.playerMatches().get(1);
        assertThat(striker.teamCode()).as("the file says Chelsea").isEqualTo(11);
        assertThat(striker.opponentCode()).isEqualTo(3);
        assertThat(striker.kickoff()).isEqualTo(Instant.parse("2024-08-17T14:00:00Z"));
        assertThat(striker.goals()).isEqualTo(1);
        assertThat(striker.started()).isTrue();
        assertThat(striker.xG()).isEqualTo(0.5);
        assertThat(striker.defensiveContribution()).as("not published that season").isZero();
        assertThat(season.rules().goal()).containsEntry(Position.GKP, 10);
        assertThat(season.rules().defensiveContribution()).containsEntry(Position.DEF, 0);
        assertThat(season.teamMatches()).hasSize(2).allMatch(match -> !match.complete());
    }

    @Test
    void theSnapshotHasThePriceAndTransfersOfThatWeek() {
        assertThat(read(Set.of()).snapshots().get(1)).satisfiesExactly(
                keeper -> assertThat(keeper.position()).isEqualTo(Position.GKP), striker -> {
                    assertThat(striker.priceTenths()).isEqualTo(102);
                    assertThat(striker.transfersInEvent()).isEqualTo(40);
                    assertThat(striker.transfersOutEvent()).isEqualTo(15);
                    // 90 players owned are 6 full squads, and 60 of them own the striker in this tiny game.
                    assertThat(striker.ownershipPct()).isEqualTo(1000);
                    assertThat(striker.status()).isEqualTo("a");
                });
    }

    @Test
    void aRowThatIsThereTwiceCountsOnce() throws IOException {
        write("gws/merged_gw.csv", HEADER + KEEPER + STRIKER + STRIKER);

        assertThat(read(Set.of()).playerMatches()).hasSize(2);
    }

    @Test
    void twoDifferentRowsForTheSameMatchAreAnError() throws IOException {
        write("gws/merged_gw.csv", HEADER + STRIKER + row("FWD", 2, false, 81, 1, 102, 60));

        assertThatThrownBy(() -> read(Set.of())).hasMessageContaining("two different rows for player 502");
    }

    @Test
    void matchesFromBeforeFplCountedStartsAreLeftOut() throws IOException {
        write("gws/merged_gw.csv", HEADER + (KEEPER + STRIKER).replace(",1.0,", ",0.0,"));

        assertThat(read(Set.of()).playerMatches()).isEmpty();
        assertThat(read(Set.of()).teamMatches()).isEmpty();
    }

    @Test
    void aSuppressedPlayerIsNowhere() {
        ArchiveSeason season = read(Set.of(502));

        assertThat(season.playerMatches()).extracting(PlayerMatchStat::playerCode).containsExactly(501);
        assertThat(season.snapshots().get(1)).extracting(PlayerSnapshot::playerCode).containsExactly(501);
    }

    @Test
    void injuryNewsNeverLeavesTheParser() {
        assertThat(CsvTable.read(archive.resolve("data/2024-25/players_raw.csv"), List.of("id", "code"), List.of())
                .toString()).contains("501").doesNotContain("Knee", "jpg");
    }

    @Test
    void aMissingColumnOrABrokenRowIsAnError() throws IOException {
        write("teams.csv", "id,name\n1,Arsenal\n");
        assertThatThrownBy(() -> read(Set.of())).hasMessageContaining("has no column code");
        write("teams.csv", "code,id,name\n3,1\n");
        assertThatThrownBy(() -> read(Set.of())).hasMessageContaining("2 cells instead of 3");
    }

    private ArchiveSeason read(Set<Integer> suppressed) {
        return new ArchiveReader(archive, suppressed).read("2024-25");
    }

    private void write(String name, String content) throws IOException {
        Path file = archive.resolve("data/2024-25").resolve(name);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }

    private static String row(String position, int element, boolean home, int minutes, int goals, int price,
            int selected) {
        return "Someone,%s,Chelsea,99.9,%d,7,1,%s,%d,1.0,%d,0,0.50,0.10,1.0,0,1,0,0,0,0,0,0,0,10,1.0,2.0,3.0,2,%d,%d,40,15\n"
                .formatted(position, element, home ? "True" : "False", minutes, goals, price, selected);
    }
}
