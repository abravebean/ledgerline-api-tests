package com.ledgerline.api.config;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Precedence and parsing of the settings. Uses the pure overloads, so the real environment doesn't matter. */
@Tag("unit")
class ConfigUnitTest {

    @Test
    void environmentWinsOverProperty() {
        assertThat(Config.baseUrl("http://env:1", "http://prop:2")).isEqualTo("http://env:1");
    }

    @Test
    void propertyIsUsedWhenEnvironmentIsUnsetOrBlank() {
        assertThat(Config.baseUrl(null, "http://prop:2")).isEqualTo("http://prop:2");
        assertThat(Config.baseUrl("  ", "http://prop:2")).isEqualTo("http://prop:2");
    }

    @Test
    void defaultsToLocalhost() {
        assertThat(Config.baseUrl(null, null)).isEqualTo("http://localhost:3000");
        assertThat(Config.baseUrl("", " ")).isEqualTo("http://localhost:3000");
    }

    @Test
    void trimsWhitespaceAndOneTrailingSlash() {
        assertThat(Config.baseUrl(" http://env:1/ ", null)).isEqualTo("http://env:1");
        assertThat(Config.baseUrl("http://env:1", null)).isEqualTo("http://env:1");
    }

    @Test
    void responseBudgetPrecedenceAndDefault() {
        assertThat(Config.responseBudgetMs("250", "900")).isEqualTo(250);
        assertThat(Config.responseBudgetMs(null, "900")).isEqualTo(900);
        assertThat(Config.responseBudgetMs(null, null)).isEqualTo(1_000);
    }

    @Test
    void responseBudgetMustBeAPositiveWholeNumber() {
        assertThatThrownBy(() -> Config.responseBudgetMs("1.5", null)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("whole number");
        assertThatThrownBy(() -> Config.responseBudgetMs("0", null)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("more than 0");
        assertThatThrownBy(() -> Config.responseBudgetMs("-5", null)).isInstanceOf(IllegalArgumentException.class);
        assertThat(Config.responseBudgetMs("1", null)).isEqualTo(1);
    }
}
