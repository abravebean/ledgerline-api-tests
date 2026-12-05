package com.ledgerline.api.client;

import com.ledgerline.api.client.StubLedgerline.Recorded;
import com.ledgerline.api.client.StubLedgerline.Reply;
import com.ledgerline.api.model.TestCustomer;
import io.restassured.response.Response;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.Map;
import java.util.NoSuchElementException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The client's own logic (session handling, headers, parsing) against a stub, no Ledgerline needed. */
@Tag("unit")
class BankClientUnitTest {

    private static final String LOGIN = "POST /bank/api/login";
    private static final String SESSION = "ll_session=tok123; Path=/bank; HttpOnly; SameSite=Strict";
    private static final String ACCOUNTS_JSON = """
            {"accounts": [
              {"id": "acc_1", "type": "checking", "name": "Everyday Checking", "number": "••••1111", "balanceCents": 12345, "balance": "$123.45"},
              {"id": "acc_2", "type": "savings", "name": "High-Yield Savings", "number": "••••2222", "balanceCents": 500, "balance": "$5.00"}
            ], "dailyLimit": "$2,500.00", "transferredToday": "$0.00"}""";

    private StubLedgerline stub;
    private BankClient client;

    @BeforeEach
    void start() throws IOException {
        stub = new StubLedgerline();
        client = new BankClient(stub.baseUrl());
    }

    @AfterEach
    void stop() {
        stub.close();
    }

    private void loginSucceeds() {
        stub.on(LOGIN, new Reply(200, "{\"name\":\"T\",\"username\":\"t_1\"}", Map.of("Set-Cookie", SESSION)));
    }

    @Test
    void loginSendsCredentialsAsJsonToTheBankApi() {
        loginSucceeds();

        client.login("t_1", "secret");

        Recorded login = stub.last();
        assertThat(login.method()).isEqualTo("POST");
        assertThat(login.path()).isEqualTo("/bank/api/login");
        assertThat(login.header("Content-Type")).startsWith("application/json");
        assertThat(login.body()).contains("\"username\":\"t_1\"").contains("\"password\":\"secret\"");
    }

    @Test
    void successfulLoginKeepsTheSessionAndSendsItOnLaterCalls() {
        loginSucceeds();
        stub.on("GET /bank/api/me", Reply.json(200, "{\"name\":\"T\",\"username\":\"t_1\"}"));

        client.login("t_1", "secret");
        client.me();

        assertThat(client.sessionToken()).isEqualTo("tok123");
        assertThat(stub.last().header("Cookie")).contains("ll_session=tok123");
    }

    @Test
    void failedLoginKeepsNoSessionEvenIfACookieComesBack() {
        stub.on(LOGIN, new Reply(401, "{\"error\":\"Invalid username or password\"}", Map.of("Set-Cookie", SESSION)));

        Response response = client.login("t_1", "wrong");

        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(client.sessionToken()).isNull();
    }

    @Test
    void loginWithoutACookieKeepsNoSession() {
        stub.on(LOGIN, Reply.json(200, "{\"name\":\"T\",\"username\":\"t_1\"}"));

        client.login("t_1", "secret");

        assertThat(client.sessionToken()).isNull();
    }

    @Test
    void aClientWithoutASessionSendsNoCookie() {
        stub.on("GET /bank/api/accounts", Reply.json(401, "{\"error\":\"Please sign in\"}"));

        client.accounts();

        assertThat(stub.last().header("Cookie")).isNull();
    }

    @Test
    void logoutForgetsTheSession() {
        loginSucceeds();
        stub.on("POST /bank/api/logout", Reply.json(204, ""));
        stub.on("GET /bank/api/me", Reply.json(401, "{\"error\":\"Please sign in\"}"));
        client.login("t_1", "secret");

        assertThat(client.logout().statusCode()).isEqualTo(204);
        assertThat(stub.last().header("Cookie")).contains("ll_session=tok123"); // logout itself carries the session
        client.me();

        assertThat(client.sessionToken()).isNull();
        assertThat(stub.last().header("Cookie")).isNull();
    }

    @Test
    void transferSendsTheBodyAndNoIdempotencyKeyByDefault() {
        stub.on("POST /bank/api/transfers", Reply.json(201, "{}"));

        client.transfer("acc_1", "acc_2", "12.34");

        Recorded transfer = stub.last();
        assertThat(transfer.body()).contains("\"fromAccountId\":\"acc_1\"", "\"toAccountId\":\"acc_2\"", "\"amount\":\"12.34\"");
        assertThat(transfer.header("Idempotency-Key")).isNull();
    }

    @Test
    void transferSendsTheIdempotencyKeyWhenGiven() {
        stub.on("POST /bank/api/transfers", Reply.json(201, "{}"));

        client.transfer("acc_1", "acc_2", "1.00", "key-12345678");

        assertThat(stub.last().header("Idempotency-Key")).isEqualTo("key-12345678");
    }

    @Test
    void transactionsUsesTheAccountIdInThePath() {
        stub.on("GET /bank/api/accounts/acc_9/transactions", Reply.json(200, "{\"transactions\":[]}"));

        assertThat(client.transactions("acc_9").statusCode()).isEqualTo(200);
        assertThat(stub.last().path()).isEqualTo("/bank/api/accounts/acc_9/transactions");
    }

    @Test
    void balanceCentsPicksTheAccountByType() {
        stub.on("GET /bank/api/accounts", Reply.json(200, ACCOUNTS_JSON));

        assertThat(client.balanceCents("checking")).isEqualTo(12_345);
        assertThat(client.balanceCents("savings")).isEqualTo(500);
    }

    @Test
    void balanceCentsFailsForAnUnknownType() {
        stub.on("GET /bank/api/accounts", Reply.json(200, ACCOUNTS_JSON));

        assertThatThrownBy(() -> client.balanceCents("brokerage")).isInstanceOf(NoSuchElementException.class);
    }

    @Test
    void balanceCentsFailsWhenNotSignedIn() {
        stub.on("GET /bank/api/accounts", Reply.json(401, "{\"error\":\"Please sign in\"}"));

        assertThatThrownBy(() -> client.balanceCents("checking")).isInstanceOf(AssertionError.class);
    }

    @Test
    void createCustomerPostsOpeningBalancesInCentsAndParsesTheCustomer() {
        stub.on("POST /bank/api/test/customers", Reply.json(201, """
                {"username": "t_abc", "password": "pw", "name": "API Test Customer", "accounts": [
                  {"id": "acc_1", "type": "checking", "name": "Everyday Checking", "number": "••••1111", "balanceCents": 100000, "balance": "$1,000.00"},
                  {"id": "acc_2", "type": "savings", "name": "High-Yield Savings", "number": "••••2222", "balanceCents": 0, "balance": "$0.00"}
                ]}"""));

        TestCustomer customer = client.createCustomer(100_000, 0);

        assertThat(stub.last().body()).contains("\"checkingCents\":100000", "\"savingsCents\":0");
        assertThat(customer.username()).isEqualTo("t_abc");
        assertThat(customer.checking().balanceCents()).isEqualTo(100_000);
        assertThat(customer.savings().id()).isEqualTo("acc_2");
    }

    @Test
    void createCustomerFailsClearlyWhenTestHooksAreOff() {
        // With DEMO_BANK_TEST_HOOKS off the route doesn't exist and Ledgerline answers 404.
        assertThatThrownBy(() -> client.createCustomer(100, 0)).isInstanceOf(AssertionError.class);
    }

    @Test
    void signInReturnsTheSameSignedInClient() {
        loginSucceeds();
        TestCustomer customer = new TestCustomer("t_1", "secret", "T", java.util.List.of());

        assertThat(client.signIn(customer)).isSameAs(client);
        assertThat(client.sessionToken()).isEqualTo("tok123");
    }

    @Test
    void signInFailsWhenTheServerRefuses() {
        stub.on(LOGIN, Reply.json(423, "{\"error\":\"Too many failed attempts\"}"));
        TestCustomer customer = new TestCustomer("t_1", "secret", "T", java.util.List.of());

        assertThatThrownBy(() -> client.signIn(customer)).isInstanceOf(AssertionError.class);
        assertThat(client.sessionToken()).isNull();
    }

    @Test
    void withTokenReplaysAnyToken() {
        stub.on("GET /bank/api/accounts", Reply.json(401, "{\"error\":\"Please sign in\"}"));

        client.withToken("stolen").get("/accounts");

        assertThat(stub.last().header("Cookie")).contains("ll_session=stolen");
        assertThat(client.sessionToken()).isNull();
    }

    @Test
    void everyRequestNamesThisClientForTheSignInRateLimit() {
        loginSucceeds();
        BankClient other = new BankClient(stub.baseUrl());

        client.login("t_1", "secret");
        String first = stub.last().header("X-Test-Client");
        client.login("t_1", "secret");
        String again = stub.last().header("X-Test-Client");
        other.login("t_1", "secret");

        assertThat(first).isEqualTo(client.clientId()).startsWith("java-");
        assertThat(again).isEqualTo(first);
        assertThat(stub.last().header("X-Test-Client")).isEqualTo(other.clientId()).isNotEqualTo(first);
    }

    @Test
    void advanceClockPostsMinutesForThatCustomer() {
        stub.on("POST /bank/api/test/customers/t_abc/clock", Reply.json(200, "{\"username\":\"t_abc\",\"now\":\"2026-01-01T00:15:00.000Z\"}"));

        assertThat(client.advanceClock("t_abc", 15).statusCode()).isEqualTo(200);
        assertThat(stub.last().body()).isEqualTo("{\"minutes\":15}");
    }

    @Test
    void remembersItsBaseUrl() {
        assertThat(client.baseUrl()).isEqualTo(stub.baseUrl());
    }
}
