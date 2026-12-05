package com.ledgerline.api.tests;

import com.ledgerline.api.client.BankClient;
import com.ledgerline.api.model.TestCustomer;
import io.restassured.response.Response;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Mass assignment (OWASP API3:2023, CWE-915): extra JSON fields a client adds must never set
 * values the server owns, such as who owns a transfer, its amount in cents, or its reference.
 */
@Tag("regression")
@Tag("abuse")
@Tag("security")
@DisplayName("Mass assignment: extra JSON fields are ignored (OWASP API3)")
class MassAssignmentTest extends ApiTest {

    @Test
    @Tag("smoke")
    @DisplayName("A transfer ignores amountCents, owner, id, reference and createdAt sent by the client")
    void transferIgnoresServerOwnedFields() {
        TestCustomer customer = BankClient.createTestCustomer(100_000, 0);
        BankClient client = BankClient.signedInAs(customer);

        Response response = client.request()
                .body(Map.of(
                        "fromAccountId", customer.checking().id(),
                        "toAccountId", customer.savings().id(),
                        "amount", "25.00",
                        "amountCents", 1,
                        "owner", "demo_user",
                        "id", "trf_injected",
                        "reference", "LL-0000",
                        "createdAt", "2000-01-01T00:00:00.000Z"))
                .post("/transfers");

        assertThat(response.statusCode()).isEqualTo(201);
        assertThat(response.jsonPath().getLong("transfer.amountCents")).isEqualTo(2_500);
        assertThat(response.jsonPath().getString("transfer.owner")).isEqualTo(customer.username());
        assertThat(response.jsonPath().getString("transfer.id")).isNotEqualTo("trf_injected");
        assertThat(response.jsonPath().getString("transfer.reference")).matches("LL-\\d+").isNotEqualTo("LL-0000");
        assertThat(response.jsonPath().getString("transfer.createdAt")).doesNotStartWith("2000-");
        assertThat(client.balanceCents("checking")).isEqualTo(97_500);
        assertThat(client.balanceCents("savings")).isEqualTo(2_500);
    }

    @Test
    @DisplayName("A duplicated JSON key can't smuggle in someone else's account")
    void duplicateKeyCannotRedirectATransfer() {
        TestCustomer alice = BankClient.createTestCustomer(100_000, 0);
        TestCustomer mallory = BankClient.createTestCustomer(100_000, 0);
        BankClient client = BankClient.signedInAs(mallory);
        // JSON.parse keeps the last of two equal keys, so a filter that only checked the first would be fooled.
        String body = """
                {"fromAccountId": "%s", "toAccountId": "%s", "amount": "10.00", "toAccountId": "%s"}"""
                .formatted(mallory.checking().id(), mallory.savings().id(), alice.checking().id());

        Response response = client.request().body(body).post("/transfers");

        assertThat(response.statusCode()).isEqualTo(404);
        assertThat(client.balanceCents("checking")).isEqualTo(100_000);
        assertThat(BankClient.signedInAs(alice).balanceCents("checking")).isEqualTo(100_000);
    }

    @Test
    @DisplayName("Sign-in ignores role or name fields and returns only the customer's own details")
    void loginIgnoresExtraFields() {
        TestCustomer customer = BankClient.createTestCustomer(100_000, 0);
        BankClient client = new BankClient();

        Response response = client.request()
                .body(Map.of(
                        "username", customer.username(),
                        "password", customer.password(),
                        "role", "admin",
                        "isAdmin", true,
                        "name", "Mallory"))
                .post("/login");

        assertThat(response.statusCode()).isEqualTo(200);
        Map<String, Object> body = response.jsonPath().getMap("$");
        assertThat(body).containsOnlyKeys("name", "username");
        assertThat(body.get("name")).isEqualTo(customer.name());
        BankClient signedIn = BankClient.signedInAs(customer);
        assertThat(signedIn.me().jsonPath().getString("name")).isEqualTo(customer.name());
    }

    @Test
    @DisplayName("The test-customer route picks its own username, password and account IDs")
    void testCustomerRouteIgnoresChosenCredentials() {
        Response response = new BankClient().request()
                .body(Map.of(
                        "name", "Mass Assignment Check",
                        "username", "demo_user",
                        "password", "chosen-password",
                        "checkingCents", 100,
                        "savingsCents", 0,
                        "accounts", List.of(Map.of("id", "acc_1001", "balanceCents", 99_999_999))))
                .post("/test/customers");

        assertThat(response.statusCode()).isEqualTo(201);
        TestCustomer created = response.as(TestCustomer.class);
        assertThat(created.username()).startsWith("t_").isNotEqualTo("demo_user");
        assertThat(created.password()).isNotEqualTo("chosen-password");
        assertThat(created.accounts()).hasSize(2);
        assertThat(created.accounts().stream().map(a -> a.id()).toList()).doesNotContain("acc_1001");
        assertThat(created.checking().balanceCents()).isEqualTo(100);
    }
}
