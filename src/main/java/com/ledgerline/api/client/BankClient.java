package com.ledgerline.api.client;

import com.ledgerline.api.config.Config;
import com.ledgerline.api.model.Account;
import com.ledgerline.api.model.TestCustomer;
import io.restassured.builder.RequestSpecBuilder;
import io.restassured.filter.log.LogDetail;
import io.restassured.http.ContentType;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static io.restassured.RestAssured.given;

/**
 * A thin client for the Ledgerline REST API (/bank/api).
 *
 * Each instance holds one customer's session token and sends it as the ll_session cookie,
 * so two clients are two independent customers. Holding the token (instead of a shared
 * cookie store) also makes a client safe to use from many threads at once, which the
 * concurrency tests rely on.
 */
public class BankClient {

    public static final String SESSION_COOKIE = "ll_session";

    /**
     * Ledgerline limits failed sign-ins per client. With its test hooks on, it takes the client
     * from this header instead of the IP, so each BankClient (one simulated customer or attacker)
     * gets its own budget and a full test run never uses up a shared one. Ignored otherwise.
     */
    public static final String TEST_CLIENT_HEADER = "X-Test-Client";

    private final String baseUrl;
    private final RequestSpecification spec;
    private final String clientId = "java-" + UUID.randomUUID();
    private volatile String sessionToken;

    /** A client for the Ledgerline at Config.baseUrl(). */
    public BankClient() {
        this(Config.baseUrl());
    }

    /** A client for the Ledgerline at baseUrl, e.g. "http://localhost:3000". */
    public BankClient(String baseUrl) {
        this.baseUrl = baseUrl;
        this.spec = new RequestSpecBuilder()
                .setBaseUri(baseUrl)
                .setBasePath("/bank/api")
                .setContentType(ContentType.JSON)
                .setAccept(ContentType.JSON)
                .addHeader(TEST_CLIENT_HEADER, clientId)
                .build();
    }

    // ------------------------------------------------------------------ test setup

    /** Creates a fresh customer through the test-only route (needs DEMO_BANK_TEST_HOOKS=true on the server). */
    public static TestCustomer createTestCustomer(long checkingCents, long savingsCents) {
        return new BankClient().createCustomer(checkingCents, savingsCents);
    }

    /** A client already signed in as the customer. */
    public static BankClient signedInAs(TestCustomer customer) {
        return new BankClient().signIn(customer);
    }

    /** Creates a fresh customer on this client's server (needs DEMO_BANK_TEST_HOOKS=true there). */
    public TestCustomer createCustomer(long checkingCents, long savingsCents) {
        Map<String, Object> body = new HashMap<>();
        body.put("name", "API Test Customer");
        body.put("checkingCents", checkingCents);
        body.put("savingsCents", savingsCents);
        return request()
                .body(body)
                .post("/test/customers")
                .then()
                .log().ifValidationFails(LogDetail.ALL)
                .statusCode(201)
                .extract()
                .as(TestCustomer.class);
    }

    /** Signs this client in as the customer, failing the test if that doesn't work. Returns this client. */
    public BankClient signIn(TestCustomer customer) {
        login(customer.username(), customer.password())
                .then()
                .log().ifValidationFails(LogDetail.ALL)
                .statusCode(200);
        return this;
    }

    /**
     * Moves one customer's clock forward on the server (test hook), so lockout expiry, session
     * timeouts and the daily-limit reset can be tested without waiting. Only that customer's
     * time changes. Needs a Ledgerline with POST /test/customers/{username}/clock.
     */
    public Response advanceClock(String username, long minutes) {
        return request()
                .body(Map.of("minutes", minutes))
                .post("/test/customers/{username}/clock", username);
    }

    // ------------------------------------------------------------------ API calls

    public Response login(String username, String password) {
        Response response = request()
                .body(Map.of("username", username, "password", password))
                .post("/login");
        String token = response.getCookie(SESSION_COOKIE);
        if (response.statusCode() == 200 && token != null) {
            sessionToken = token;
        }
        return response;
    }

    public Response logout() {
        Response response = request().post("/logout");
        sessionToken = null;
        return response;
    }

    public Response me() {
        return request().get("/me");
    }

    public Response accounts() {
        return request().get("/accounts");
    }

    public Response transactions(String accountId) {
        return request().get("/accounts/{id}/transactions", accountId);
    }

    public Response transfer(String fromAccountId, String toAccountId, String amount) {
        return transfer(fromAccountId, toAccountId, amount, null);
    }

    public Response transfer(String fromAccountId, String toAccountId, String amount, String idempotencyKey) {
        RequestSpecification req = request()
                .body(Map.of("fromAccountId", fromAccountId, "toAccountId", toAccountId, "amount", amount));
        if (idempotencyKey != null) {
            req.header("Idempotency-Key", idempotencyKey);
        }
        return req.post("/transfers");
    }

    // ------------------------------------------------------------------ helpers

    /** Current balance in cents of this customer's account of the given type ("checking" or "savings"). */
    public long balanceCents(String type) {
        List<Account> accounts = accounts()
                .then().statusCode(200)
                .extract().jsonPath().getList("accounts", Account.class);
        return accounts.stream()
                .filter(a -> a.type().equals(type))
                .findFirst()
                .orElseThrow()
                .balanceCents();
    }

    public String sessionToken() {
        return sessionToken;
    }

    /** A request with this client's session cookie, when signed in. */
    public RequestSpecification request() {
        RequestSpecification req = given().spec(spec);
        String token = sessionToken;
        if (token != null) {
            req.cookie(SESSION_COOKIE, token);
        }
        return req;
    }

    /** A request that replays a given session token, e.g. one that should no longer work. */
    public static RequestSpecification withSessionToken(String token) {
        return new BankClient().withToken(token);
    }

    /** A request to this client's server that carries the given session token instead of its own. */
    public RequestSpecification withToken(String token) {
        return given().spec(spec).cookie(SESSION_COOKIE, token);
    }

    public String baseUrl() {
        return baseUrl;
    }

    /** The id this client sends in X-Test-Client. */
    public String clientId() {
        return clientId;
    }
}
