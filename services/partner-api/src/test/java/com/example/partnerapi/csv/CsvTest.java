package com.example.partnerapi.csv;

import org.junit.jupiter.api.Test;

import java.io.StringWriter;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CsvTest {

    @Test
    void parsesQuotesEscapesMultilineAndCrlf() {
        List<CsvReader.Row> rows = CsvReader.parse("a,b,c\r\n\"x,1\",\"say \"\"hi\"\"\",\"two\nlines\"\r\n\r\nlast,,\n");
        assertThat(rows).hasSize(3);
        assertThat(rows.get(1).cells()).containsExactly("x,1", "say \"hi\"", "two\nlines");
        assertThat(rows.get(2).line()).isEqualTo(5);                 // multi-line field + blank line counted
        assertThat(rows.get(2).cells()).containsExactly("last", "", "");
    }

    @Test
    void rejectsMalformedQuoting() {
        assertThatThrownBy(() -> CsvReader.parse("a\n\"open")).hasMessageContaining("line 2");
        assertThatThrownBy(() -> CsvReader.parse("ab\"c")).hasMessageContaining("unexpected quote");
        assertThatThrownBy(() -> CsvReader.parse("\"a\"b")).hasMessageContaining("after a closing quote");
    }

    @Test
    void writerQuotesAndNeutralisesFormulas() throws Exception {
        StringWriter out = new StringWriter();
        CsvWriter w = new CsvWriter(out);
        w.row(Arrays.asList("=1+1", "+cmd", "-x", "@SUM(A1)", "a,b", "q\"q", null, CsvWriter.rawNumber("-5.00"), "plain"));
        assertThat(out.toString()).isEqualTo("'=1+1,'+cmd,'-x,'@SUM(A1),\"a,b\",\"q\"\"q\",,-5.00,plain\r\n");
    }

    @Test
    void roundTrips() throws Exception {
        StringWriter out = new StringWriter();
        new CsvWriter(out).row(List.of("multi\r\nline", "\"quoted\"", "comma,inside"));
        assertThat(CsvReader.parse(out.toString()).get(0).cells())
                .containsExactly("multi\r\nline", "\"quoted\"", "comma,inside");
    }
}
