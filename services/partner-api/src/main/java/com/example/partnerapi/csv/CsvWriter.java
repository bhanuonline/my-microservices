package com.example.partnerapi.csv;

import java.io.IOException;
import java.io.Writer;
import java.util.List;

/**
 * Minimal RFC 4180 CSV writer with <b>CSV-injection</b> protection.
 *
 * <p>Spreadsheet programs execute cells starting with {@code = + - @} (and tab / CR) as
 * formulas: a product named {@code =HYPERLINK("http://evil","Click")} in an export becomes a
 * live link or worse when a partner opens the file in Excel (OWASP "CSV Injection"). Such cells
 * are prefixed with a single quote, which spreadsheets display as text. Numeric columns
 * written by the API itself (amounts, quantities) are passed with {@link #rawNumber} so negative
 * numbers aren't mangled.
 *
 * <p>Lines end with CRLF as RFC 4180 specifies.
 */
public final class CsvWriter {

    private final Writer out;

    /** @param out destination (not closed by this class) */
    public CsvWriter(Writer out) {
        this.out = out;
    }

    /**
     * Marks a value as an API-generated number, exempt from formula escaping.
     *
     * @param value number text
     * @return marker
     */
    public static Object rawNumber(String value) {
        return new Raw(value);
    }

    private record Raw(String value) {
    }

    /**
     * @param cells values; {@code null} becomes an empty cell
     * @throws IOException on write failure
     */
    public void row(List<?> cells) throws IOException {
        StringBuilder line = new StringBuilder();
        for (int i = 0; i < cells.size(); i++) {
            if (i > 0) {
                line.append(',');
            }
            Object cell = cells.get(i);
            if (cell instanceof Raw raw) {
                line.append(quote(raw.value()));
            } else if (cell != null) {
                line.append(quote(neutralise(cell.toString())));
            }
        }
        out.write(line.append("\r\n").toString());
    }

    /**
     * @param value cell text
     * @return text that no spreadsheet will evaluate as a formula
     */
    static String neutralise(String value) {
        if (!value.isEmpty() && "=+-@\t\r".indexOf(value.charAt(0)) >= 0) {
            return "'" + value;
        }
        return value;
    }

    private static String quote(String value) {
        boolean needs = value.indexOf(',') >= 0 || value.indexOf('"') >= 0
                || value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0;
        return needs ? '"' + value.replace("\"", "\"\"") + '"' : value;
    }
}
