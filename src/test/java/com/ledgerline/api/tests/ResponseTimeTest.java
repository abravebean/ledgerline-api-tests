package com.ledgerline.api.tests;

import com.ledgerline.api.client.BankClient;
import com.ledgerline.api.config.Config;
import com.ledgerline.api.model.TestCustomer;
import io.restassured.response.Response;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A response-time budget for each customer-facing call: a guard against an accidental
 * slowdown (an N+1 lookup, a blocking call), not a load test.
 *
 * The budget is generous on purpose (1000 ms by default; set LEDGERLINE_RESPONSE_BUDGET_MS or
 * -Dledgerline.responseBudgetMs), and each check uses the median of 5 calls after a warm-up,
 * so one slow call on a busy CI runner doesn't fail the build. See docs/FLAKY_TESTS.md.
 */
@Tag("regression")
@Tag("performance")
@DisplayName("Response-time budget")
class ResponseTimeTest extends ApiTest {

    private static final int SAMPLES = 5;

    private TestCustomer customer;
    private BankClient client;
    private long budgetMs;

    @BeforeEach
    void warmUp() {
        budgetMs = Config.responseBudgetMs();
        customer = BankClient.createTestCustomer(100_000, 0);
        client = BankClient.signedInAs(customer); // first calls pay for JIT and connection setup
        client.accounts().then().statusCode(200);
    }

    @Test
    @DisplayName("Sign-in")
    void signIn() {
        assertWithinBudget("POST /login", () -> new BankClient().login(customer.username(), customer.password()), 200);
    }

    @Test
    @DisplayName("Accounts and balances")
    void accounts() {
        assertWithinBudget("GET /accounts", client::accounts, 200);
    }

    @Test
    @DisplayName("Transaction history")
    void history() {
        assertWithinBudget("GET /accounts/{id}/transactions", () -> client.transactions(customer.checking().id()), 200);
    }

    @Test
    @DisplayName("Transfer")
    void transfer() {
        assertWithinBudget("POST /transfers", () -> client.transfer(customer.checking().id(), customer.savings().id(), "1.00"), 201);
    }

    @Test
    @DisplayName("A refused transfer is just as quick (validation doesn't hang)")
    void refusedTransfer() {
        assertWithinBudget("POST /transfers (422)", () -> client.transfer(customer.checking().id(), customer.savings().id(), "5000.00"), 422);
    }

    private void assertWithinBudget(String call, Supplier<Response> request, int expectedStatus) {
        long[] times = new long[SAMPLES];
        for (int i = 0; i < SAMPLES; i++) {
            Response response = request.get();
            assertThat(response.statusCode()).as(call).isEqualTo(expectedStatus);
            times[i] = response.time();
        }
        Arrays.sort(times);
        long median = times[SAMPLES / 2];
        assertThat(median)
                .as("%s median of %d calls (all: %s ms) vs budget %d ms", call, SAMPLES, Arrays.toString(times), budgetMs)
                .isLessThanOrEqualTo(budgetMs);
    }
}
