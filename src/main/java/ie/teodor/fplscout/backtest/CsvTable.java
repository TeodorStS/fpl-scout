package ie.teodor.fplscout.backtest;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** Reads chosen columns of a CSV file. The other columns, such as names and injury news, are not kept. */
final class CsvTable {

    private CsvTable() {
    }

    /** @throws IllegalArgumentException if a column is missing or a row has the wrong length */
    static List<Row> read(Path file, List<String> required, List<String> optional) {
        String text;
        try {
            text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read " + file, e);
        }
        Map<String, Integer> wanted = new HashMap<>();
        List<String> header = new ArrayList<>();
        List<Row> rows = new ArrayList<>();
        parse(text, cells -> {
            if (header.isEmpty()) {
                header.addAll(cells);
                required.forEach(column -> {
                    if (!header.contains(column)) {
                        throw new IllegalArgumentException(file + " has no column " + column);
                    }
                    wanted.put(column, header.indexOf(column));
                });
                optional.stream().filter(header::contains)
                        .forEach(column -> wanted.put(column, header.indexOf(column)));
                return;
            }
            if (cells.size() != header.size()) {
                throw new IllegalArgumentException(file + " has a row with " + cells.size() + " cells instead of "
                        + header.size());
            }
            Map<String, String> values = new HashMap<>();
            wanted.forEach((column, index) -> values.put(column, cells.get(index)));
            rows.add(new Row(values));
        });
        return rows;
    }

    /** A cell in quotes may contain commas, line breaks and doubled quotes. */
    private static void parse(String text, Consumer<List<String>> onRow) {
        List<String> cells = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quoted) {
                if (c != '"') {
                    cell.append(c);
                } else if (i + 1 < text.length() && text.charAt(i + 1) == '"') {
                    cell.append('"');
                    i++;
                } else {
                    quoted = false;
                }
            } else if (c == '"') {
                quoted = true;
            } else if (c == ',') {
                cells.add(cell.toString());
                cell.setLength(0);
            } else if (c == '\n') {
                cells.add(cell.toString());
                cell.setLength(0);
                onRow.accept(List.copyOf(cells));
                cells.clear();
            } else if (c != '\r') {
                cell.append(c);
            }
        }
        if (!cell.isEmpty() || !cells.isEmpty()) {
            cells.add(cell.toString());
            onRow.accept(List.copyOf(cells));
        }
    }

    /** Two rows are equal when all chosen columns are. */
    record Row(Map<String, String> values) {

        String text(String column) {
            return values.get(column);
        }

        /** Some seasons write whole numbers as 1.0. A column that this season doesn't have counts as 0. */
        int number(String column) {
            return (int) decimal(column);
        }

        double decimal(String column) {
            String value = values.get(column);
            return value == null || value.isEmpty() ? 0 : Double.parseDouble(value);
        }

        boolean flag(String column) {
            return values.get(column).equalsIgnoreCase("true");
        }
    }
}
