package com.ledgerline.api.tests;

import com.ledgerline.api.client.BankClient;
import com.ledgerline.api.model.TestCustomer;
import io.restassured.response.Response;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A negative transfer would move money the wrong way (from savings into checking while debiting
 * nothing), so every spelling of a negative amount must be refused and no balance may change.
 */
@Tag("regression")
@Tag("abuse")
@Tag("rules")
@DisplayName("Negative amounts are refused, however they're written")
class NegativeAmountTest extends ApiTest {

    @Test
    @Tag("smoke")
    @DisplayName("A negative JSON number (not a string) is refused")
    void negativeNumberIsRefused() {
        TestCustomer customer = BankClient.createTestCustomer(100_000, 100_000);
        BankClient client = BankClient.signedInAs(customer);

        Response response = client.request()
                .body(Map.of("fromAccountId", customer.checking().id(), "toAccountId", customer.savings().id(), "amount", -20))
                .post("/transfers");

        assertRefusedWithNoMoneyMoved(client, response);
    }

    @ParameterizedTest(name = "\"{0}\" is refused")
    @ValueSource(strings = {
            "-0.01",
            "-0",
            "-1000.00",
            " -5",
            "--5",
            "\u22125.00", // U+2212 MINUS SIGN, which looks like "-"
            "(5.00)",     // accounting notation for a negative amount
            "+5.00",
    })
    void negativeSpellingsAreRefused(String amount) {
        TestCustomer customer = BankClient.createTestCustomer(100_000, 100_000);
        BankClient client = BankClient.signedInAs(customer);

        Response response = client.request()
                .contentType("application/json; charset=UTF-8")
                .body(Map.of("fromAccountId", customer.checking().id(), "toAccountId", customer.savings().id(), "amount", amount))
                .post("/transfers");

        assertRefusedWithNoMoneyMoved(client, response);
    }

    @ParameterizedTest(name = "{0} = {1} is refused")
    @CsvSource({
            "checkingCents, -100",
            "savingsCents, -1",
    })
    void negativeOpeningBalanceIsRefused(String field, long cents) {
        Map<String, Object> body = new HashMap<>(Map.of("name", "Negative Opening", "checkingCents", 100, "savingsCents", 100));
        body.put(field, cents);

        Response response = new BankClient().request().body(body).post("/test/customers");

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(response.jsonPath().getString("field")).isEqualTo(field);
    }

    @Test
    @DisplayName("Opening balances must be whole cents: 10.5 and \"100\" are refused")
    void openingBalanceMustBeWholeCents() {
        Response fraction = new BankClient().request()
                .body(Map.of("name", "Fraction", "checkingCents", 10.5, "savingsCents", 0))
                .post("/test/customers");
        Response text = new BankClient().request()
                .body(Map.of("name", "Text", "checkingCents", "100", "savingsCents", 0))
                .post("/test/customers");

        assertThat(fraction.statusCode()).isEqualTo(400);
        assertThat(text.statusCode()).isEqualTo(400);
    }

    private static void assertRefusedWithNoMoneyMoved(BankClient client, Response response) {
        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(response.jsonPath().getString("field")).isEqualTo("amount");
        assertThat(client.balanceCents("checking")).isEqualTo(100_000);
        assertThat(client.balanceCents("savings")).isEqualTo(100_000);
    }
}
