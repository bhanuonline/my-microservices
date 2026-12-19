package com.example.partnerapi.csv;

import java.util.ArrayList;
import java.util.List;

/**
 * Minimal RFC 4180 parser: comma separator, double-quote quoting with {@code ""} escapes,
 * CRLF or LF line ends, quoted fields may span lines. Strict: an unterminated quote or a
 * stray quote inside an unquoted field is an error, reported with its line number, rather
 * than silently producing shifted columns.
 *
 * <p>Input is the whole (size-limited) file as a string; uploads are capped at a few MB,
 * so streaming isn't needed here.
 */
public final class CsvReader {

    /** A parsed record with the line it started on (1-based, header = line 1). */
    public record Row(int line, List<String> cells) {
    }

    /** Malformed CSV. */
    public static class CsvFormatException extends RuntimeException {
        private final int line;

        /**
         * @param line    1-based line
         * @param message problem
         */
        public CsvFormatException(int line, String message) {
            super("line %d: %s".formatted(line, message));
            this.line = line;
        }

        /** @return 1-based line of the problem */
        public int getLine() {
            return line;
        }
    }

    private CsvReader() {
    }

    /**
     * @param text CSV content (BOM already removed)
     * @return records, blank lines skipped
     */
    public static List<Row> parse(String text) {
        List<Row> rows = new ArrayList<>();
        List<String> cells = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean quoted = false;
        boolean wasQuoted = false;
        int line = 1;
        int rowStart = 1;
        int i = 0;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < text.length() && text.charAt(i + 1) == '"') {
                        cell.append('"');
                        i++;
                    } else {
                        quoted = false;
                    }
                } else {
                    if (c == '\n') {
                        line++;
                    }
                    cell.append(c);
                }
            } else if (c == '"') {
                if (cell.length() > 0 || wasQuoted) {
                    throw new CsvFormatException(line, "unexpected quote inside an unquoted field");
                }
                quoted = true;
                wasQuoted = true;
            } else if (c == ',') {
                cells.add(cell.toString());
                cell.setLength(0);
                wasQuoted = false;
            } else if (c == '\r' || c == '\n') {
                if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') {
                    i++;
                }
                cells.add(cell.toString());
                addIfNotBlank(rows, rowStart, cells);
                cells = new ArrayList<>();
                cell.setLength(0);
                wasQuoted = false;
                line++;
                rowStart = line;
            } else {
                if (wasQuoted) {
                    throw new CsvFormatException(line, "characters after a closing quote");
                }
                cell.append(c);
            }
            i++;
        }
        if (quoted) {
            throw new CsvFormatException(rowStart, "unterminated quoted field");
        }
        if (cell.length() > 0 || !cells.isEmpty() || wasQuoted) {
            cells.add(cell.toString());
            addIfNotBlank(rows, rowStart, cells);
        }
        return rows;
    }

    private static void addIfNotBlank(List<Row> rows, int line, List<String> cells) {
        if (!(cells.size() == 1 && cells.get(0).isBlank())) {
            rows.add(new Row(line, List.copyOf(cells)));
        }
    }
}
