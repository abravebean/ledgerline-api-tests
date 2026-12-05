package com.ledgerline.api.config;

/**
 * Where the tests find Ledgerline, and how long a response may take.
 * Precedence: environment variable, then system property (set in pom.xml, override with -D...), then the default.
 */
public final class Config {

    static final String DEFAULT_BASE_URL = "http://localhost:3000";
    static final long DEFAULT_RESPONSE_BUDGET_MS = 1_000;

    private Config() {
    }

    /** LEDGERLINE_BASE_URL, then -Dledgerline.baseUrl, then http://localhost:3000. */
    public static String baseUrl() {
        return baseUrl(System.getenv("LEDGERLINE_BASE_URL"), System.getProperty("ledgerline.baseUrl"));
    }

    /**
     * The most a single API call may take in the response-time tests:
     * LEDGERLINE_RESPONSE_BUDGET_MS, then -Dledgerline.responseBudgetMs, then 1000 ms.
     */
    public static long responseBudgetMs() {
        return responseBudgetMs(System.getenv("LEDGERLINE_RESPONSE_BUDGET_MS"), System.getProperty("ledgerline.responseBudgetMs"));
    }

    static String baseUrl(String fromEnv, String fromProperty) {
        return stripSlash(firstSet(fromEnv, fromProperty, DEFAULT_BASE_URL));
    }

    static long responseBudgetMs(String fromEnv, String fromProperty) {
        String value = firstSet(fromEnv, fromProperty, String.valueOf(DEFAULT_RESPONSE_BUDGET_MS));
        long ms;
        try {
            ms = Long.parseLong(value);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Response budget must be a whole number of milliseconds, got: " + value, e);
        }
        if (ms <= 0) {
            throw new IllegalArgumentException("Response budget must be more than 0 ms, got: " + ms);
        }
        return ms;
    }

    private static String firstSet(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) {
                return v.trim();
            }
        }
        throw new IllegalStateException("No value and no default");
    }

    private static String stripSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }
}
