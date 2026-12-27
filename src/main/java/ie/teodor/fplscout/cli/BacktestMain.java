package ie.teodor.fplscout.cli;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import ie.teodor.fplscout.backtest.ArchiveReader;
import ie.teodor.fplscout.backtest.ArchiveSeason;
import ie.teodor.fplscout.backtest.BacktestReport;
import ie.teodor.fplscout.backtest.BacktestSummary;
import ie.teodor.fplscout.backtest.SeasonTest;
import ie.teodor.fplscout.backtest.Tuner;
import ie.teodor.fplscout.domain.Season;
import ie.teodor.fplscout.scoring.ModelParameters;
import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.ValueSerializer;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.module.SimpleModule;

/**
 * Tests or tunes the model on past seasons, without Spring and without a database.
 *
 * <pre>
 * BacktestMain test ARCHIVE SEASON [SUPPRESSED]
 * BacktestMain tune ARCHIVE SEASON,SEASON,... VERSION [SUPPRESSED]
 * </pre>
 *
 * ARCHIVE is a local copy of github.com/vaastav/Fantasy-Premier-League, a season looks like 2025-26, and
 * SUPPRESSED are the codes of players who must be left out, with commas between them.
 */
public class BacktestMain {

    private static final Path RESULTS = Path.of("src/main/resources/backtest");
    /** Every single projection, for a closer look. In a folder that Git ignores. */
    private static final Path PREDICTIONS = Path.of("target/backtest");

    public static void main(String[] args) throws IOException {
        if (args.length < 3 || !Set.of("test", "tune").contains(args[0])
                || args[0].equals("tune") && args.length < 4) {
            System.err.println("Usage: test ARCHIVE SEASON [SUPPRESSED]"
                    + " | tune ARCHIVE SEASON,SEASON,... VERSION [SUPPRESSED]");
            System.exit(2);
        }
        int options = args[0].equals("test") ? 3 : 4;
        Set<Integer> suppressed = args.length <= options ? Set.of() : Arrays.stream(args[options].split(","))
                .map(code -> Integer.valueOf(code.strip())).collect(Collectors.toSet());
        System.out.println("Suppressed players left out: " + suppressed.size());
        ArchiveReader archive = new ArchiveReader(Path.of(args[1]), suppressed);
        if (args[0].equals("test")) {
            test(archive, args[2]);
        } else {
            tune(archive, List.of(args[2].split(",")), args[3]);
        }
    }

    private static void test(ArchiveReader archive, String season) throws IOException {
        SeasonTest test = new SeasonTest(ModelParameters.DEFAULT, archive.read(season),
                archive.read(Season.before(season)));
        BacktestSummary summary = test.summary();
        System.out.println(BacktestReport.of(summary));

        Path predictions = PREDICTIONS.resolve(season + "-predictions.csv");
        Files.createDirectories(PREDICTIONS);
        Files.write(predictions, test.predictions());
        Path result = RESULTS.resolve(season + ".json");
        Files.createDirectories(RESULTS);
        JsonMapper json = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT)
                .addModule(new SimpleModule().addSerializer(double.class, new Rounded())
                        .addSerializer(Double.class, new Rounded())).build();
        Files.writeString(result, json.writeValueAsString(summary) + "\n");
        System.out.println("Written to " + result + " and " + predictions);
    }

    private static void tune(ArchiveReader archive, List<String> seasons, String version) {
        List<ArchiveSeason> loaded = new ArrayList<>();
        seasons.forEach(season -> loaded.add(archive.read(season)));
        ModelParameters best = new Tuner(loaded, System.out::println).tune(ModelParameters.DEFAULT, version);
        System.out.println("Best settings: " + best);
    }

    /** More digits would suggest a precision that the test doesn't have. */
    private static class Rounded extends ValueSerializer<Double> {

        @Override
        public void serialize(Double value, JsonGenerator json, SerializationContext context) {
            json.writeNumber(Math.round(value * 1000) / 1000.0);
        }
    }
}
