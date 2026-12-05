package com.ledgerline.api.support;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Unit tests for the money helper. No server needed. */
@Tag("unit")
class MoneyUnitTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            0.01          | 1         | $0.01          | 0.01
            0             | 0         | $0.00          | 0.00
            1250          | 125000    | $1,250.00      | 1250.00
            '$1,000.00'   | 100000    | $1,000.00      | 1000.00
            999.99        | 99999     | $999.99        | 999.99
            1000000.00    | 100000000 | $1,000,000.00  | 1000000.00
            -5.00         | -500      | -$5.00         | -5.00
            '-$1,234.56'  | -123456   | -$1,234.56     | -1234.56
            """)
    void convertsWithoutFloatingPoint(String input, long cents, String display, String plain) {
        assertThat(Money.toCents(input)).isEqualTo(cents);
        assertThat(Money.format(cents)).isEqualTo(display);
        assertThat(Money.plain(cents)).isEqualTo(plain);
    }

    @Test
    void sumsThatBreakFloatingPointStayExact() {
        assertThat(Money.toCents("0.10") + Money.toCents("0.20")).isEqualTo(Money.toCents("0.30"));
    }

    @Test
    void fractionsOfACentAreRefused() {
        assertThatThrownBy(() -> Money.toCents("1.234")).isInstanceOf(ArithmeticException.class);
    }

    @Test
    void textIsRefused() {
        assertThatThrownBy(() -> Money.toCents("ten")).isInstanceOf(NumberFormatException.class);
    }

    @Test
    void formatIgnoresTheDefaultLocale() {
        Locale before = Locale.getDefault();
        try {
            Locale.setDefault(Locale.GERMANY); // would give "1.250,00" with a locale-sensitive format
            assertThat(Money.format(125_000)).isEqualTo("$1,250.00");
        } finally {
            Locale.setDefault(before);
        }
    }

    @Test
    void formatHandlesTheExtremes() {
        assertThat(Money.format(Long.MAX_VALUE)).isEqualTo("$92,233,720,368,547,758.07");
        assertThat(Money.format(Long.MIN_VALUE)).isEqualTo("-$92,233,720,368,547,758.08");
    }
}
