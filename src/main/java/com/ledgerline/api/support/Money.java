package com.ledgerline.api.support;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;

/** Converts between display amounts ("$1,250.00") and integer cents, without floating point. */
public final class Money {

    private Money() {
    }

    /**
     * "$1,250.00" or "1250" -> 125000. A leading "-" is kept ("-$5.00" -> -500).
     * Throws ArithmeticException for fractions of a cent ("1.234") and NumberFormatException for non-numbers.
     */
    public static long toCents(String amount) {
        String plain = amount.replace("$", "").replace(",", "").trim();
        return new BigDecimal(plain).movePointRight(2).longValueExact();
    }

    /** 125000 -> "1250.00", the format the API accepts */
    public static String plain(long cents) {
        return BigDecimal.valueOf(cents).movePointLeft(2).setScale(2).toPlainString();
    }

    /**
     * 125000 -> "$1,250.00", -500 -> "-$5.00": the format Ledgerline displays.
     * Always US-style separators, whatever the JVM's default locale.
     */
    public static String format(long cents) {
        DecimalFormat dollars = new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(Locale.US));
        String sign = cents < 0 ? "-" : "";
        return sign + "$" + dollars.format(BigDecimal.valueOf(cents).movePointLeft(2).abs());
    }
}
