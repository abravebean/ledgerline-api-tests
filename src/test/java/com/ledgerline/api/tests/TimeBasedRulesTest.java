package com.ledgerline.api.tests;

import com.ledgerline.api.client.BankClient;
import com.ledgerline.api.model.TestCustomer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Rules that depend on time, tested without waiting: Ledgerline's test hook moves one
 * customer's clock forward. Only that customer's time changes, so these tests stay
 * independent of every other test.
 */
@Tag("regression")
@Tag("rules")
@DisplayName("Time-based rules (per-customer test clock)")
class TimeBasedRulesTest extends ApiTest {

    @Test
    @DisplayName("A locked sign-in stays locked for 14 minutes and opens at 15")
    void lockoutExpiresAfterFifteenMinutes() {
        TestCustomer customer = BankClient.createTestCustomer(100_000, 0);
        BankClient client = new BankClient();
        for (int i = 0; i < 3; i++) {
            client.login(customer.username(), "wrong-" + i);
        }
        assertThat(client.login(customer.username(), customer.password()).statusCode()).isEqualTo(423);

        client.advanceClock(customer.username(), 14).then().statusCode(200);
        assertThat(client.login(customer.username(), customer.password()).statusCode()).isEqualTo(423);

        client.advanceClock(customer.username(), 1).then().statusCode(200);
        assertThat(client.login(customer.username(), customer.password()).statusCode()).isEqualTo(200);
    }

    @Test
    @DisplayName("A session ends after 15 idle minutes; a request before then keeps it alive")
    void sessionEndsAfterFifteenIdleMinutes() {
        TestCustomer customer = BankClient.createTestCustomer(100_000, 0);
        BankClient client = BankClient.signedInAs(customer);

        client.advanceClock(customer.username(), 14);
        assertThat(client.accounts().statusCode()).isEqualTo(200); // resets the idle timer
        client.advanceClock(customer.username(), 14);
        assertThat(client.accounts().statusCode()).isEqualTo(200);
        client.advanceClock(customer.username(), 15);
        assertThat(client.accounts().statusCode()).isEqualTo(401);
    }

    @Test
    @DisplayName("Moving one customer's clock doesn't end anyone else's session")
    void clockIsPerCustomer() {
        TestCustomer moved = BankClient.createTestCustomer(100_000, 0);
        TestCustomer bystander = BankClient.createTestCustomer(100_000, 0);
        BankClient bystanderClient = BankClient.signedInAs(bystander);

        new BankClient().advanceClock(moved.username(), 60).then().statusCode(200);

        assertThat(bystanderClient.accounts().statusCode()).isEqualTo(200);
    }

    @Test
    @DisplayName("The $2,500.00 daily limit starts again the next day")
    void dailyLimitResetsTheNextDay() {
        TestCustomer customer = BankClient.createTestCustomer(0, 1_000_000);
        BankClient client = BankClient.signedInAs(customer);
        String from = customer.savings().id();
        String to = customer.checking().id();
        assertThat(client.transfer(from, to, "2500.00").statusCode()).isEqualTo(201);
        assertThat(client.transfer(from, to, "0.01").statusCode()).isEqualTo(422);

        client.advanceClock(customer.username(), 24 * 60).then().statusCode(200);
        client.signIn(customer); // a day later the old session has long expired

        assertThat(client.transfer(from, to, "2500.00").statusCode()).isEqualTo(201);
        assertThat(client.balanceCents("checking")).isEqualTo(500_000);
    }

    @Test
    @DisplayName("The clock only moves forward, by up to 7 days, for a customer that exists")
    void clockHookValidatesItsInput() {
        TestCustomer customer = BankClient.createTestCustomer(100, 0);
        BankClient client = new BankClient();

        for (long minutes : new long[] {0, -5, 7 * 24 * 60 + 1}) {
            assertThat(client.advanceClock(customer.username(), minutes).statusCode()).as("minutes = %d", minutes).isEqualTo(400);
        }
        assertThat(client.advanceClock("t_does_not_exist", 5).statusCode()).isEqualTo(404);
    }
}
