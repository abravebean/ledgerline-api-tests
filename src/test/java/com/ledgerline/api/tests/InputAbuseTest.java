package com.ledgerline.api.tests;

import com.ledgerline.api.client.BankClient;
import com.ledgerline.api.model.TestCustomer;
import io.restassured.http.ContentType;
import io.restassured.response.Response;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Input the UI would never send: bodies over the size limit, broken JSON, the wrong content
 * type, and Unicode that is easy to get wrong (non-ASCII digits, emoji, bidi controls).
 * The rule in every case: a clean 4xx, no money moves, and the session still works.
 */
@Tag("regression")
@Tag("abuse")
@Tag("input-validation")
@DisplayName("Oversized, malformed and unusual input")
class InputAbuseTest extends ApiTest {

    private static final String UTF8_JSON = "application/json; charset=UTF-8";

    // ------------------------------------------------------------------ size

    @Test
    @DisplayName("A body over the 10 kB limit is refused with 413 and moves no money")
    void oversizedBodyIsRefused() {
        TestCustomer customer = BankClient.createTestCustomer(100_000, 0);
        BankClient client = BankClient.signedInAs(customer);

        Response response = client.request()
                .body(transfer(customer, "10.00", "x".repeat(20_000)))
                .post("/transfers");

        assertThat(response.statusCode()).isEqualTo(413);
        assertNoMoneyMovedAndSessionWorks(client);
    }

    @Test
    @DisplayName("A memo far over 80 characters (body under the limit) is cut to 80")
    void longMemoIsTruncated() {
        TestCustomer customer = BankClient.createTestCustomer(100_000, 0);
        BankClient client = BankClient.signedInAs(customer);

        Response response = client.request()
                .body(transfer(customer, "10.00", "m".repeat(9_000)))
                .post("/transfers");

        assertThat(response.statusCode()).isEqualTo(201);
        assertThat(response.jsonPath().getString("transfer.memo")).isEqualTo("m".repeat(80));
    }

    // ------------------------------------------------------------------ malformed JSON

    @ParameterizedTest(name = "[{index}] {0}")
    @ValueSource(strings = {
            "{\"amount\": \"10.00\"",              // truncated
            "{amount: \"10.00\"}",                 // unquoted key
            "{\"amount\": \"10.00\",}",            // trailing comma
            "{'amount': '10.00'}",                 // single quotes
            "null",
            "\"10.00\"",
            "42",
            "[]",
            "",
    })
    void malformedJsonIsRefused(String body) {
        TestCustomer customer = BankClient.createTestCustomer(100_000, 0);
        BankClient client = BankClient.signedInAs(customer);

        Response response = client.request().body(body).post("/transfers");

        assertThat(response.statusCode()).isEqualTo(400);
        assertNoMoneyMovedAndSessionWorks(client);
    }

    @Test
    @DisplayName("A valid JSON transfer sent as text/plain isn't parsed, so nothing moves")
    void wrongContentTypeIsNotParsed() {
        TestCustomer customer = BankClient.createTestCustomer(100_000, 0);
        BankClient client = BankClient.signedInAs(customer);
        String json = """
                {"fromAccountId": "%s", "toAccountId": "%s", "amount": "10.00"}"""
                .formatted(customer.checking().id(), customer.savings().id());

        Response response = client.request().contentType(ContentType.TEXT).body(json).post("/transfers");

        assertThat(response.statusCode()).isEqualTo(400);
        assertNoMoneyMovedAndSessionWorks(client);
    }

    @Test
    @Disabled("Known defect in Ledgerline: body-parser errors (malformed JSON, 413) fall through to "
            + "Express's default handler, which answers in HTML and, without NODE_ENV=production, includes "
            + "the stack trace and node_modules paths. Enable when the bank router has a JSON error handler. "
            + "See docs/FLAKY_TESTS.md, 'Known defects'.")
    @DisplayName("Parser errors are JSON and reveal no stack trace")
    void parserErrorsRevealNoInternals() {
        BankClient client = BankClient.signedInAs(BankClient.createTestCustomer(100_000, 0));

        for (Response response : new Response[] {
                client.request().body("{\"amount\":").post("/transfers"),
                client.request().body(Map.of("memo", "x".repeat(20_000))).post("/transfers")}) {
            assertThat(response.contentType()).startsWith("application/json");
            assertThat(response.asString()).doesNotContain("node_modules", "    at ");
            assertThat(response.jsonPath().getString("error")).isNotBlank();
        }
    }

    // ------------------------------------------------------------------ Unicode

    @ParameterizedTest(name = "amount \"{0}\" is refused")
    @ValueSource(strings = {
            "\uFF11\uFF10\uFF10",   // 100 in fullwidth digits
            "\u0661\u0660\u0660",   // 100 in Arabic-Indic digits
            "\u0967\u0966\u0966",   // 100 in Devanagari digits
            "1\u200B00",            // zero-width space inside the number
            "10\u200E",             // trailing left-to-right mark
            "1\u066B0",             // Arabic decimal separator instead of "."
    })
    void nonAsciiDigitsAreRefused(String amount) {
        TestCustomer customer = BankClient.createTestCustomer(100_000, 0);
        BankClient client = BankClient.signedInAs(customer);

        Response response = client.request().contentType(UTF8_JSON).body(transfer(customer, amount, null)).post("/transfers");

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(response.jsonPath().getString("field")).isEqualTo("amount");
        assertNoMoneyMovedAndSessionWorks(client);
    }

    @ParameterizedTest(name = "[{index}] memo round-trips unchanged")
    @ValueSource(strings = {
            "Caf\u00E9 \u2615 \u65E5\u672C \u05E2\u05D1\u05E8\u05D9\u05EA \uD83D\uDE42",          // accents, CJK, Hebrew, emoji
            "e\u0301\u0301\u0301 \u1100\u1161\u11A8",                                                 // combining marks, Hangul jamo
            "\u202Eevil.exe\u202C and \u200Bzero\u200Dwidth",                                         // bidi override, zero-width
            "quote \" backslash \\ tab \t newline \n nul \u0000 end",                                 // JSON escapes
    })
    void unusualMemoIsStoredExactly(String memo) {
        TestCustomer customer = BankClient.createTestCustomer(100_000, 0);
        BankClient client = BankClient.signedInAs(customer);

        Response response = client.request().contentType(UTF8_JSON).body(transfer(customer, "1.00", memo)).post("/transfers");

        // Stored verbatim: escaping is the job of whatever displays it. What matters here is no 500,
        // no mangled bytes, and the right amount moved.
        assertThat(response.statusCode()).isEqualTo(201);
        assertThat(response.jsonPath().getString("transfer.memo")).isEqualTo(memo);
        assertThat(client.transactions(customer.checking().id()).jsonPath().getString("transactions[0].description"))
                .isEqualTo("Transfer to High-Yield Savings: " + memo);
        assertThat(client.balanceCents("checking")).isEqualTo(99_900);
    }

    @Test
    @Disabled("Known defect in Ledgerline: the memo is cut with String.slice(0, 80), which counts UTF-16 "
            + "code units, so an emoji at position 80 is split and the stored memo ends in a lone surrogate "
            + "(invalid Unicode). Enable when Ledgerline truncates by code point. See docs/FLAKY_TESTS.md, 'Known defects'.")
    @DisplayName("Truncating a memo never splits an emoji")
    void truncationKeepsUnicodeValid() {
        TestCustomer customer = BankClient.createTestCustomer(100_000, 0);
        BankClient client = BankClient.signedInAs(customer);
        String memo = "a".repeat(79) + "\uD83D\uDE00"; // 81 UTF-16 units: the emoji straddles the 80 limit

        String stored = client.request().contentType(UTF8_JSON).body(transfer(customer, "1.00", memo)).post("/transfers")
                .then().statusCode(201).extract().jsonPath().getString("transfer.memo");

        assertThat(stored.codePoints().noneMatch(cp -> cp >= 0xD800 && cp <= 0xDFFF))
                .as("no unpaired surrogate in %s", stored.codePoints().mapToObj(Integer::toHexString).toList())
                .isTrue();
    }

    @Test
    @DisplayName("A customer name with emoji, accents and CJK comes back exactly as created")
    void unicodeNameRoundTrips() {
        String name = "Zo\u00EB \u00C5ngstr\u00F6m-\u674E \uD83C\uDF31";
        TestCustomer customer = new BankClient().request().contentType(UTF8_JSON)
                .body(Map.of("name", name, "checkingCents", 100, "savingsCents", 0))
                .post("/test/customers")
                .then().statusCode(201).extract().as(TestCustomer.class);

        assertThat(customer.name()).isEqualTo(name);
        assertThat(BankClient.signedInAs(customer).me().jsonPath().getString("name")).isEqualTo(name);
    }

    @Test
    @DisplayName("Look-alike and invisible characters in a username don't sign in as the real customer")
    void lookAlikeUsernamesAreDifferentUsers() {
        TestCustomer customer = BankClient.createTestCustomer(100_000, 0);
        BankClient client = new BankClient();
        String real = customer.username(); // e.g. t_1a2b3c4d5e

        for (String fake : new String[] {real + "\u200B", "\u200B" + real, real.replace("t_", "\u0442_"), real.toUpperCase()}) {
            assertThat(client.request().contentType(UTF8_JSON)
                    .body(Map.of("username", fake, "password", customer.password()))
                    .post("/login").statusCode())
                    .as("sign in as %s", fake.codePoints().mapToObj(Integer::toHexString).toList())
                    .isEqualTo(401);
        }
    }

    // ------------------------------------------------------------------ helpers

    private static Map<String, Object> transfer(TestCustomer customer, String amount, String memo) {
        Map<String, Object> body = new java.util.HashMap<>();
        body.put("fromAccountId", customer.checking().id());
        body.put("toAccountId", customer.savings().id());
        body.put("amount", amount);
        if (memo != null) {
            body.put("memo", memo);
        }
        return body;
    }

    private static void assertNoMoneyMovedAndSessionWorks(BankClient client) {
        assertThat(client.balanceCents("checking")).isEqualTo(100_000);
        assertThat(client.balanceCents("savings")).isZero();
    }
}
