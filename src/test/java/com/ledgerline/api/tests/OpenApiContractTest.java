package com.ledgerline.api.tests;

import com.ledgerline.api.client.BankClient;
import com.ledgerline.api.model.Account;
import com.ledgerline.api.model.TestCustomer;
import io.restassured.path.json.JsonPath;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.lang.reflect.RecordComponent;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks this suite against the contract Ledgerline publishes (GET /bank/api/openapi.json),
 * so a change on either side shows up as a failing test instead of a silent mismatch:
 * every operation and status code the tests rely on is documented, and the fields the
 * client maps are the ones the spec promises. (Ledgerline's own tests check that its real
 * responses match the spec's schemas.)
 */
@Tag("regression")
@Tag("contract")
@DisplayName("Ledgerline's OpenAPI contract")
class OpenApiContractTest extends ApiTest {

    private static JsonPath spec;

    @BeforeAll
    static void loadSpec() {
        spec = new BankClient().request().get("/openapi.json").then().statusCode(200).extract().jsonPath();
    }

    @Test
    @Tag("smoke")
    @DisplayName("Ledgerline publishes an OpenAPI 3.1 document")
    void specIsPublished() {
        assertThat(spec.getString("openapi")).startsWith("3.1.");
        assertThat(spec.getString("servers[0].url")).isEqualTo("/bank/api");
    }

    @ParameterizedTest(name = "{0} {1} documents {2}")
    @CsvSource({
            "post, /login, 200 401 423 429",
            "post, /logout, 204",
            "get, /me, 200 401",
            "get, /accounts, 200 401",
            "get, /accounts/{id}/transactions, 200 401 404",
            "post, /transfers, 200 201 400 401 404 409 413 422",
            "post, /test/customers, 201 400",
            "post, /test/customers/{username}/clock, 200 400 404",
            "get, /test/integrity, 200",
    })
    void everyStatusTheSuiteReliesOnIsDocumented(String method, String path, String statuses) {
        Map<String, Object> responses = spec.getMap("paths.'" + path + "'." + method + ".responses");
        assertThat(responses).as("%s %s in the spec", method.toUpperCase(), path).isNotNull();
        assertThat(responses.keySet()).containsAll(List.of(statuses.split(" ")));
    }

    @Test
    @DisplayName("The client's Account record has exactly the fields the spec requires")
    void accountRecordMatchesTheSpec() {
        Set<String> recordFields = Arrays.stream(Account.class.getRecordComponents()).map(RecordComponent::getName).collect(Collectors.toSet());
        Set<String> specFields = Set.copyOf(spec.getList("components.schemas.Account.required", String.class));

        assertThat(recordFields).isEqualTo(specFields);
    }

    @Test
    @DisplayName("The TestCustomer record has exactly the fields the spec requires")
    void testCustomerRecordMatchesTheSpec() {
        Set<String> recordFields = Arrays.stream(TestCustomer.class.getRecordComponents()).map(RecordComponent::getName).collect(Collectors.toSet());
        Set<String> specFields = Set.copyOf(spec.getList("components.schemas.TestCustomer.required", String.class));

        assertThat(recordFields).isEqualTo(specFields);
    }

    @Test
    @DisplayName("Money is integer cents in the spec, never a floating-point number")
    void moneyIsIntegerCents() {
        assertThat(spec.getString("components.schemas.Cents.type")).isEqualTo("integer");
        assertThat(spec.getString("components.schemas.Account.properties.balanceCents.'$ref'")).isEqualTo("#/components/schemas/Cents");
        assertThat(spec.getString("components.schemas.Transfer.properties.amountCents.type")).isEqualTo("integer");
    }
}
