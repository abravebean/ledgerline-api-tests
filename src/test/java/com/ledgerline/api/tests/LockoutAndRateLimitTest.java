package com.ledgerline.api.tests;

import com.ledgerline.api.client.BankClient;
import com.ledgerline.api.model.TestCustomer;
import io.restassured.response.Response;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Password guessing (OWASP API4:2023 resource consumption, A07 authentication failures).
 * Ledgerline locks a username after 3 failures in a row, and limits failed sign-ins per client
 * (100 in 10 minutes). These tests check both counters: what resets the lockout, whether
 * parallel guesses can get past it, that one locked username or one limited client doesn't
 * affect anyone else, and that spraying one password across many usernames is stopped.
 */
@Tag("regression")
@Tag("abuse")
@Tag("security")
@DisplayName("Lockout and rate limiting")
class LockoutAndRateLimitTest extends ApiTest {

    @Test
    @DisplayName("A successful sign-in resets the failure count: 2 wrong, right, 2 wrong is not a lockout")
    void successResetsTheFailureCount() {
        TestCustomer customer = BankClient.createTestCustomer(100_000, 0);
        BankClient client = new BankClient();

        assertThat(client.login(customer.username(), "wrong-1").statusCode()).isEqualTo(401);
        assertThat(client.login(customer.username(), "wrong-2").statusCode()).isEqualTo(401);
        assertThat(client.login(customer.username(), customer.password()).statusCode()).isEqualTo(200);
        assertThat(client.login(customer.username(), "wrong-3").statusCode()).isEqualTo(401);
        assertThat(client.login(customer.username(), "wrong-4").statusCode()).isEqualTo(401);
        assertThat(client.login(customer.username(), customer.password()).statusCode()).isEqualTo(200);
    }

    @Test
    @DisplayName("30 guesses fired at once still get only 2 tries before the lock")
    void parallelGuessesCannotOutrunTheLock() throws Exception {
        TestCustomer customer = BankClient.createTestCustomer(100_000, 0);
        BankClient client = new BankClient();
        int guesses = 30;

        ExecutorService pool = Executors.newFixedThreadPool(guesses);
        CountDownLatch startGate = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();
        for (int i = 0; i < guesses; i++) {
            String guess = "guess-" + i;
            results.add(pool.submit(() -> {
                startGate.await();
                return client.login(customer.username(), guess).statusCode();
            }));
        }
        startGate.countDown();
        List<Integer> statuses = new ArrayList<>();
        for (Future<Integer> f : results) {
            statuses.add(f.get(60, TimeUnit.SECONDS));
        }
        pool.shutdown();

        // Failures 1 and 2 are 401; the 3rd sets the lock and every later attempt is refused unchecked.
        assertThat(statuses).filteredOn(s -> s == 401).hasSize(2);
        assertThat(statuses).filteredOn(s -> s == 423).hasSize(guesses - 2);
        assertThat(client.login(customer.username(), customer.password()).statusCode()).isEqualTo(423);
    }

    @Test
    @DisplayName("Locking one username doesn't lock another customer")
    void lockIsPerUsername() {
        TestCustomer victim = BankClient.createTestCustomer(100_000, 0);
        TestCustomer bystander = BankClient.createTestCustomer(100_000, 0);
        BankClient client = new BankClient();
        for (int i = 0; i < 3; i++) {
            client.login(victim.username(), "wrong-" + i);
        }

        assertThat(client.login(victim.username(), victim.password()).statusCode()).isEqualTo(423);
        assertThat(new BankClient().login(bystander.username(), bystander.password()).statusCode()).isEqualTo(200);
    }

    @Test
    @DisplayName("One client spraying a password across 101 usernames is refused with 429 and Retry-After")
    void passwordSprayingIsThrottled() {
        // Ledgerline allows 100 failed sign-ins per client in 10 minutes (LOGIN_FAILURES_PER_CLIENT).
        // Every username here is different, so no username's own lockout ever trips.
        BankClient sprayer = new BankClient(); // its own X-Test-Client id, so no other test's budget is used
        for (int i = 0; i < 100; i++) {
            assertThat(sprayer.login("spray_" + i + "_" + System.nanoTime(), "Winter2026!").statusCode()).as("attempt %d", i + 1).isEqualTo(401);
        }

        Response refused = sprayer.login("spray_last_" + System.nanoTime(), "Winter2026!");

        assertThat(refused.statusCode()).isEqualTo(429);
        assertThat(Long.parseLong(refused.getHeader("Retry-After"))).isBetween(1L, 600L);
        assertThat(refused.jsonPath().getString("error")).contains("Too many failed sign-in attempts");
    }

    @Test
    @DisplayName("Another client is not affected by one client's limit")
    void rateLimitIsPerClient() {
        TestCustomer customer = BankClient.createTestCustomer(100_000, 0);
        BankClient sprayer = new BankClient();
        for (int i = 0; i < 101; i++) {
            sprayer.login("noise_" + i + "_" + System.nanoTime(), "x");
        }
        assertThat(sprayer.login(customer.username(), customer.password()).statusCode()).isEqualTo(429);

        assertThat(new BankClient().login(customer.username(), customer.password()).statusCode()).isEqualTo(200);
    }
}
