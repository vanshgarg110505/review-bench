package com.reviewbench.reporting;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class CsvWriterTest {

    @Test
    void quotesCommasQuotesAndNewlines() {
        String csv = new CsvWriter().row(List.of("a,b", "say \"hi\"", "line1\nline2", "plain")).toString();
        assertThat(csv).isEqualTo("\"a,b\",\"say \"\"hi\"\"\",\"line1\nline2\",plain\r\n");
    }

    @Test
    void nullsAreEmptyAndNumbersUntouched() {
        assertThat(new CsvWriter().row(Arrays.asList(null, 12, -3.5, "-7")).toString()).isEqualTo(",12,-3.5,-7\r\n");
    }

    @Test
    void formulaPrefixesFromUntrustedTextAreNeutralized() {
        for (String evil : List.of("=cmd|' /C calc'!A0", "+SUM(A1)", "-2+3", "@SUM(A1)", "\tx")) {
            assertThat(CsvWriter.escape(evil)).as(evil).startsWith("'");
        }
    }
}
