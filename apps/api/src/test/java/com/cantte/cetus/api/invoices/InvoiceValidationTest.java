package com.cantte.cetus.api.invoices;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;

import com.cantte.cetus.api.support.ConsoleFixtures;
import com.cantte.cetus.api.support.ConsoleUser;
import com.cantte.cetus.api.support.Credits;
import com.cantte.cetus.persistence.entity.DocumentEntity;
import io.quarkus.arc.Arc;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import io.restassured.path.json.JsonPath;
import io.restassured.specification.RequestSpecification;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

@QuarkusTest
class InvoiceValidationTest {

    @Test
    void aValidInvoiceIsCheckedWithoutTakingANumberOrStoringIt() {
        ConsoleUser user = ConsoleUser.newOrganization();
        ConsoleFixtures.bootstrap(user, "Prevalida SAS");
        String issuerId = ConsoleFixtures.onboard(user).issuerId();
        String apiKey = testKey(user);

        JsonPath result = validate(apiKey, invoice(issuerId));

        assertThat(result.getBoolean("valid")).isTrue();
        assertThat(result.getString("issuerId")).isEqualTo(issuerId);
        assertThat(result.getDouble("totals.lineExtension")).isEqualTo(100000.0);
        assertThat(result.getDouble("totals.payable")).isEqualTo(119000.0);
        // The customer has no email: the DIAN only notifies it.
        assertThat(result.getList("findings.code")).containsExactly("CAK55");
        assertThat(result.getString("findings[0].severity")).isEqualTo("WARNING");
        assertThat(result.getString("findings[0].field")).isEqualTo("customer.email");
        assertThat(result.getString("findings[0].dianRule")).isEqualTo("CAK55");
        assertThat(result.getString("findings[0].fixHint.docsUrl")).endsWith("#cak55");

        assertThat(QuarkusTransaction.requiringNew()
                        .call(() -> DocumentEntity.count("issuerId", UUID.fromString(issuerId))))
                .as("nothing is stored")
                .isZero();
        String number = api(apiKey)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .body(invoice(issuerId))
                .post("/v1/invoices")
                .then()
                .statusCode(202)
                .extract()
                .path("number");
        assertThat(number).as("validating took no number").isEqualTo("SETP990000000");
    }

    @Test
    void everyProblemIsReportedWithTheDianRuleItAvoids() {
        ConsoleUser user = ConsoleUser.newOrganization();
        ConsoleFixtures.bootstrap(user, "Muchos errores SAS");
        String issuerId = ConsoleFixtures.onboard(user).issuerId();
        String apiKey = testKey(user);

        Map<String, Object> invoice = invoice(issuerId);
        invoice.put("currency", "USD");
        invoice.put("payment", Map.of("method", "CREDIT", "meansCode", "ZZ"));
        invoice.put(
                "lines",
                List.of(
                        line(Map.of("unitPrice", 0)),
                        line(Map.of("unitCode", "ZZZ")),
                        line(Map.of("taxes", List.of(Map.of("type", "IVA", "percent", 7))))));
        invoice.put("customer", customer(Map.of("email", "cliente@example.com", "address", address("99999", "11"))));

        JsonPath result = validate(apiKey, invoice);

        assertThat(result.getBoolean("valid")).isFalse();
        assertThat((Object) result.get("totals"))
                .as("no totals while a line is invalid")
                .isNull();
        assertThat(result.getList("findings.code"))
                .containsExactly(
                        "currency_not_supported",
                        "customer_address_invalid",
                        "payment_due_date_required",
                        "payment_means_invalid",
                        "line_price_invalid",
                        "line_unit_invalid",
                        "line_tax_invalid");
        assertThat(result.getList("findings.field"))
                .containsExactly(
                        "currency",
                        "customer.address.municipalityCode",
                        "payment.dueDate",
                        "payment.meansCode",
                        "lines[0].unitPrice",
                        "lines[1].unitCode",
                        "lines[2].taxes");
        assertThat(result.getList("findings.dianRule"))
                .containsExactly("FAD15a", "FAK09", null, "FAN03", "FAW01", "FAV05", "FAX14");
        assertThat(result.getList("findings.severity")).containsOnly("ERROR");
        assertThat(result.getString("findings[0].fixHint.field")).isEqualTo("currency");
        assertThat((Object) result.get("findings[2].fixHint"))
                .as("no hint without a DIAN rule")
                .isNull();
    }

    @Test
    void everyProblemOfOneLineIsReported() {
        ConsoleUser user = ConsoleUser.newOrganization();
        ConsoleFixtures.bootstrap(user, "Una linea SAS");
        String issuerId = ConsoleFixtures.onboard(user).issuerId();
        Map<String, Object> invoice = invoice(issuerId);
        invoice.put("customer", customer(Map.of("email", "cliente@example.com")));
        invoice.put(
                "lines",
                List.of(line(Map.of(
                        "unitPrice", 0, "unitCode", "ZZZ", "taxes", List.of(Map.of("type", "IVA", "percent", 7))))));

        JsonPath result = validate(testKey(user), invoice);

        assertThat(result.getList("findings.code"))
                .containsExactly("line_price_invalid", "line_unit_invalid", "line_tax_invalid");
        assertThat(result.getList("findings.field"))
                .containsExactly("lines[0].unitPrice", "lines[0].unitCode", "lines[0].taxes");
        assertThat(result.getList("findings.dianRule")).containsExactly("FAW01", "FAV05", "FAX14");
        assertThat((Object) result.get("totals")).isNull();
    }

    @Test
    void aMunicipalityOfAnotherDepartmentIsCdg01() {
        ConsoleUser user = ConsoleUser.newOrganization();
        ConsoleFixtures.bootstrap(user, "Departamento SAS");
        String issuerId = ConsoleFixtures.onboard(user).issuerId();
        Map<String, Object> invoice = invoice(issuerId);
        invoice.put("customer", customer(Map.of("email", "cliente@example.com", "address", address("11001", "05"))));

        JsonPath result = validate(testKey(user), invoice);

        assertThat(result.getList("findings.dianRule")).containsExactly("CDG01");
        assertThat(result.getString("findings[0].field")).isEqualTo("customer.address.departmentCode");
    }

    @Test
    void anIssuerThatCannotIssueIsAFinding() {
        ConsoleUser user = ConsoleUser.newOrganization();
        ConsoleFixtures.bootstrap(user, "Sin emisor SAS");
        ConsoleFixtures.onboard(user);
        Map<String, Object> invoice = invoice(UUID.randomUUID().toString());

        api(testKey(user))
                .body(invoice)
                .post("/v1/invoices/validate")
                .then()
                .statusCode(200)
                .body("valid", equalTo(false))
                .body("issuerId", nullValue())
                .body("findings[0].code", equalTo("issuer_not_found"))
                .body("findings[0].field", equalTo("issuerId"));
    }

    @Test
    void aProductionRangeWaitingForItsKeyAndMissingCreditsAreFindings() {
        ConsoleUser user = ConsoleUser.newOrganization();
        String accountId = ConsoleFixtures.bootstrap(user, "Clave pendiente valida SAS");
        ConsoleFixtures.Onboarding live =
                ConsoleFixtures.completeSetup(user, ConsoleFixtures.createIssuer(user, "900123456", "LIVE"));
        user.request()
                .post("/console/issuers/%s/numbering-ranges/%s/technical-key-from-dian"
                        .formatted(live.issuerId(), live.rangeId()))
                .then()
                .statusCode(200);
        String liveKey = user.request()
                .body(Map.of("name", "ERP", "environment", "LIVE"))
                .post("/console/api-keys")
                .then()
                .statusCode(200)
                .extract()
                .path("secret");
        Credits.expireAll(UUID.fromString(accountId));

        api(liveKey)
                .body(invoice(live.issuerId()))
                .post("/v1/invoices/validate")
                .then()
                .statusCode(200)
                .body("valid", equalTo(false))
                .body("findings.code", hasItem("technical_key_pending"))
                .body("findings.code", hasItem("no_active_product"));

        Arc.container()
                .instance(Credits.class)
                .get()
                .grant(
                        UUID.fromString(accountId),
                        "CONTADOR",
                        10,
                        OffsetDateTime.now().plusMonths(1));
        api(liveKey)
                .body(invoice(live.issuerId()))
                .post("/v1/invoices/validate")
                .then()
                .statusCode(200)
                .body("findings.code", not(hasItem("no_active_product")));
    }

    @Test
    void aMalformedRequestIsRefusedAsWhenIssuing() {
        ConsoleUser user = ConsoleUser.newOrganization();
        ConsoleFixtures.bootstrap(user, "Malformada SAS");
        String issuerId = ConsoleFixtures.onboard(user).issuerId();
        Map<String, Object> invoice = invoice(issuerId);
        invoice.remove("lines");

        api(testKey(user))
                .body(invoice)
                .post("/v1/invoices/validate")
                .then()
                .statusCode(400)
                .body("code", equalTo("invalid_request"));
    }

    private static JsonPath validate(String apiKey, Map<String, Object> invoice) {
        return api(apiKey)
                .body(invoice)
                .post("/v1/invoices/validate")
                .then()
                .statusCode(200)
                .extract()
                .jsonPath();
    }

    private static String testKey(ConsoleUser user) {
        return user.request()
                .body(Map.of("name", "ERP", "environment", "TEST"))
                .post("/console/api-keys")
                .then()
                .statusCode(200)
                .extract()
                .path("secret");
    }

    private static RequestSpecification api(String apiKey) {
        return given().header("Authorization", "Bearer " + apiKey).contentType(ContentType.JSON);
    }

    private static Map<String, Object> invoice(String issuerId) {
        Map<String, Object> invoice = new HashMap<>();
        invoice.put("issuerId", issuerId);
        invoice.put("customer", customer(Map.of()));
        invoice.put("payment", Map.of("method", "CASH", "meansCode", "10"));
        invoice.put("lines", List.of(line(Map.of())));
        return invoice;
    }

    private static Map<String, Object> customer(Map<String, Object> fields) {
        Map<String, Object> customer = new HashMap<>(Map.of(
                "personType", "NATURAL_PERSON",
                "identificationType", "CITIZEN_ID",
                "identificationNumber", "1020304050",
                "legalName", "Consumidor Final"));
        customer.putAll(fields);
        return customer;
    }

    private static Map<String, Object> line(Map<String, Object> fields) {
        Map<String, Object> line = new HashMap<>(Map.of(
                "itemCode",
                "SERV-1",
                "description",
                "Servicio",
                "quantity",
                1,
                "unitPrice",
                100000,
                "taxes",
                List.of(Map.of("type", "IVA", "percent", 19))));
        line.putAll(fields);
        return line;
    }

    private static Map<String, Object> address(String municipalityCode, String departmentCode) {
        return Map.of(
                "municipalityCode", municipalityCode,
                "cityName", "Bogotá, D.C.",
                "departmentCode", departmentCode,
                "departmentName", "Bogotá",
                "line", "Calle 1 # 2-3");
    }
}
