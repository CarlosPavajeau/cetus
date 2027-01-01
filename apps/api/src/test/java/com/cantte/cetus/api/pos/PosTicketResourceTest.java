package com.cantte.cetus.api.pos;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

import com.cantte.cetus.api.support.ConsoleFixtures;
import com.cantte.cetus.api.support.ConsoleUser;
import com.cantte.cetus.domain.model.DocumentStatus;
import com.cantte.cetus.persistence.entity.DocumentEntity;
import io.quarkus.hibernate.orm.panache.Panache;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import io.restassured.path.json.JsonPath;
import io.restassured.response.ValidatableResponse;
import io.restassured.specification.RequestSpecification;
import java.time.Duration;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** POS tickets through the public API. */
@QuarkusTest
class PosTicketResourceTest {

    private static final Map<String, Object> REGISTER = Map.of(
            "plate", "CAJA-001",
            "location", "Tienda centro",
            "cashier", "Ana Pérez",
            "saleCode", "V-100");

    @Test
    void aMinimalTicketIsForTheFinalConsumer() {
        String key = sandboxKey();

        JsonPath created = create(key, ticket()).statusCode(202).extract().jsonPath();

        assertThat(created.getString("status")).isEqualTo("RECEIVED");
        assertThat(created.getString("number")).startsWith("POSS");
        assertThat(created.getString("cude")).isNull();
        assertThat(created.getString("qrUrl")).isNull();
        assertThat(created.getString("totals.payable")).isEqualTo("119000.0");
        assertThat(created.getList("deliveries")).isEmpty();
        UUID id = UUID.fromString(created.getString("id"));
        Object[] row = row(id);
        assertThat(row[0]).isEqualTo("POS_TICKET");
        assertThat((String) row[1])
                .contains("\"plate\": \"CAJA-001\"", "\"type\": \"Caja\"", "\"saleCode\": \"V-100\"")
                .contains("\"buyerPoints\": 0");
        assertThat((String) row[2])
                .contains("\"identificationNumber\": \"222222222222\"", "\"legalName\": \"Consumidor Final\"")
                .contains("\"identificationType\": \"CITIZEN_ID\"", "\"personType\": \"NATURAL_PERSON\"")
                .contains("\"taxSchemeId\": \"ZZ\"", "\"taxSchemeName\": \"No aplica\"", "R-99-PN")
                .contains("\"email\": null");
        assertThat((String) row[3]).isEqualTo("POSS");
        assertThat((Long) row[4]).isPositive();

        JsonPath fetched = api(key).get("/v1/pos-tickets/" + id)
                .then()
                .statusCode(200)
                .extract()
                .jsonPath();
        assertThat(fetched.getString("number")).isEqualTo(created.getString("number"));
        assertThat(fetched.getString("environment")).isEqualTo("SANDBOX");
    }

    @Test
    void anIdentifiedBuyerAndTheRegisterAreKept() {
        String key = sandboxKey();
        Map<String, Object> body = ticket();
        body.put("externalReference", "V-100");
        body.put("buyerPoints", 250);
        Map<String, Object> register = new HashMap<>(REGISTER);
        register.put("type", "Datáfono");
        body.put("register", register);
        body.put(
                "customer",
                Map.of(
                        "personType", "NATURAL_PERSON",
                        "identificationType", "CITIZEN_ID",
                        "identificationNumber", "1020304050",
                        "legalName", "Carlos Gómez",
                        "email", "carlos@cliente.test"));

        String id = create(key, body).statusCode(202).extract().path("id");

        Object[] row = row(UUID.fromString(id));
        assertThat((String) row[1]).contains("\"type\": \"Datáfono\"", "\"buyerPoints\": 250");
        assertThat((String) row[2]).contains("\"identificationNumber\": \"1020304050\"", "carlos@cliente.test");
        assertThat(api(key).get("/v1/pos-tickets/" + id)
                        .then()
                        .statusCode(200)
                        .extract()
                        .<String>path("externalReference"))
                .isEqualTo("V-100");
    }

    @Test
    void theQrPointsToTheCatalogOnceThereIsACude() {
        String key = sandboxKey();
        String id = create(key, ticket()).statusCode(202).extract().path("id");
        QuarkusTransaction.requiringNew().run(() -> {
            DocumentEntity doc = DocumentEntity.findById(UUID.fromString(id));
            doc.status = DocumentStatus.ACCEPTED;
            doc.cufe = "abc123";
        });

        JsonPath fetched = api(key).get("/v1/pos-tickets/" + id)
                .then()
                .statusCode(200)
                .extract()
                .jsonPath();

        assertThat(fetched.getString("cude")).isEqualTo("abc123");
        assertThat(fetched.getString("qrUrl"))
                .isEqualTo("https://catalogo-vpfe-hab.dian.gov.co/document/searchqr?documentkey=abc123");
    }

    @Test
    void theSameIdempotencyKeyReplaysTheFirstTicket() {
        String key = sandboxKey();
        String idempotencyKey = UUID.randomUUID().toString();
        String id = api(key).header("Idempotency-Key", idempotencyKey)
                .body(ticket())
                .post("/v1/pos-tickets")
                .then()
                .statusCode(202)
                .extract()
                .path("id");

        api(key).header("Idempotency-Key", idempotencyKey)
                .body(ticket())
                .post("/v1/pos-tickets")
                .then()
                .statusCode(202)
                .header("Idempotent-Replayed", "true")
                .body("id", org.hamcrest.Matchers.equalTo(id));
        api(key).body(ticket()).post("/v1/pos-tickets").then().statusCode(400);
    }

    @Test
    void everyRegisterFieldIsChecked() {
        String key = sandboxKey();
        Map<String, Object> missing = ticket();
        missing.remove("register");
        create(key, missing).statusCode(400).body("errors.field", org.hamcrest.Matchers.hasItem("register"));
        for (String field : List.of("plate", "location", "cashier", "type", "saleCode")) {
            // A key per field: the cases together pass its burst.
            key = sandboxKey();
            for (Object value : new Object[] {" ", "x".repeat(101), "uno\ndos"}) {
                Map<String, Object> register = new HashMap<>(REGISTER);
                register.put(field, value);
                Map<String, Object> body = ticket();
                body.put("register", register);
                create(key, body)
                        .statusCode(400)
                        .body("errors.field", org.hamcrest.Matchers.hasItem("register." + field));
            }
            if (!field.equals("type")) {
                Map<String, Object> register = new HashMap<>(REGISTER);
                register.remove(field);
                Map<String, Object> body = ticket();
                body.put("register", register);
                create(key, body)
                        .statusCode(400)
                        .body("errors.field", org.hamcrest.Matchers.hasItem("register." + field));
            }
        }
        Map<String, Object> points = ticket();
        points.put("buyerPoints", -1);
        create(key, points).statusCode(400).body("errors.field", org.hamcrest.Matchers.hasItem("buyerPoints"));
    }

    /** The size limit does not stop the pattern: every constraint of a field runs, on up to 1 MB of body. */
    @Test
    void aLongRegisterFieldIsRefusedInLinearTime() {
        String value = "x".repeat(50_000) + "\n";
        long started = System.nanoTime();

        assertThat(value.matches(PosTicketRequest.SINGLE_LINE)).isFalse();

        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(1));
    }

    @ParameterizedTest
    @CsvSource({"a, true", "' a b ', true", "'a\tb', true", "'', false", "' ', false", "'\t', false"})
    void aRegisterFieldIsOneLineWithSomethingInIt(String value, boolean accepted) {
        assertThat(value.matches(PosTicketRequest.SINGLE_LINE)).isEqualTo(accepted);
        for (String lineBreak : List.of("\n", "\r", "\u0085", "\u2028", "\u2029")) {
            assertThat((value + lineBreak).matches(PosTicketRequest.SINGLE_LINE))
                    .isFalse();
            assertThat((lineBreak + value).matches(PosTicketRequest.SINGLE_LINE))
                    .isFalse();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"pos-tickets", "invoices", "invoices/validate", "credit-notes", "debit-notes"})
    void aNullNoteIsABadRequest(String path) {
        Map<String, Object> body = path.equals("pos-tickets") ? ticket() : invoice();
        body.put("notes", Collections.singletonList(null));

        api(sandboxKey())
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .body(body)
                .post("/v1/" + path)
                .then()
                .statusCode(400)
                .body("errors.field", org.hamcrest.Matchers.hasItem(org.hamcrest.Matchers.startsWith("notes")));
    }

    @Test
    void outsideTheSandboxTheTicketNeedsItsOwnSoftwareAndRange() {
        ConsoleUser user = ConsoleUser.newOrganization();
        ConsoleFixtures.bootstrap(user, "POS SAS");
        String issuerId = ConsoleFixtures.onboard(user).issuerId();
        String key = key(user, "TEST");

        create(key, ticket())
                .statusCode(422)
                .body("code", org.hamcrest.Matchers.equalTo("issuer_missing_pos_software"));
        // Invoicing is not affected.
        api(key).header("Idempotency-Key", UUID.randomUUID().toString())
                .body(invoice())
                .post("/v1/invoices")
                .then()
                .statusCode(202);

        posSoftware(issuerId);
        create(key, ticket()).statusCode(422).body("code", org.hamcrest.Matchers.equalTo("no_active_numbering_range"));

        posRange(user, issuerId);
        String number = create(key, ticket()).statusCode(202).extract().path("number");
        assertThat(number).startsWith("EPOS");
    }

    @Test
    void theInvoicingSetupAndThePosSetupDoNotTouchEachOther() {
        ConsoleUser user = ConsoleUser.newOrganization();
        ConsoleFixtures.bootstrap(user, "Two softwares SAS");
        String issuerId = ConsoleFixtures.onboard(user).issuerId();
        posSoftware(issuerId);
        posRange(user, issuerId);
        String key = key(user, "TEST");
        create(key, ticket()).statusCode(202);

        // Saving the invoicing software again replaces the invoicing one only.
        user.request()
                .body(Map.of(
                        "softwareId",
                        ConsoleFixtures.SOFTWARE_ID,
                        "pin",
                        ConsoleFixtures.PIN,
                        "testSetId",
                        UUID.randomUUID().toString()))
                .put("/console/issuers/" + issuerId + "/software")
                .then()
                .statusCode(200);

        create(key, ticket()).statusCode(202);
        api(key).header("Idempotency-Key", UUID.randomUUID().toString())
                .body(invoice())
                .post("/v1/invoices")
                .then()
                .statusCode(202);
        JsonPath detail = user.request()
                .get("/console/issuers/" + issuerId)
                .then()
                .statusCode(200)
                .extract()
                .jsonPath();
        assertThat(detail.getList("testSet.documents.documentType"))
                .containsExactly("INVOICE", "CREDIT_NOTE", "DEBIT_NOTE");
        assertThat(detail.getInt("testSet.documents[0].inProgress")).isEqualTo(1);
    }

    @Test
    void ticketsAndInvoicesDoNotShareEndpoints() {
        String key = sandboxKey();
        String ticket = create(key, ticket()).statusCode(202).extract().path("id");
        String invoice = api(key).header("Idempotency-Key", UUID.randomUUID().toString())
                .body(invoice())
                .post("/v1/invoices")
                .then()
                .statusCode(202)
                .extract()
                .path("id");
        QuarkusTransaction.requiringNew().run(() -> {
            DocumentEntity doc = DocumentEntity.findById(UUID.fromString(ticket));
            doc.status = DocumentStatus.ACCEPTED;
        });

        api(key).get("/v1/invoices/" + ticket).then().statusCode(404);
        api(key).get("/v1/invoices/" + ticket + "/files/xml").then().statusCode(404);
        api(key).get("/v1/pos-tickets/" + invoice).then().statusCode(404);
        api(key).get("/v1/pos-tickets/" + invoice + "/files/xml").then().statusCode(404);
        api(key).get("/v1/pos-tickets/" + ticket + "/files/xml").then().statusCode(404);
        for (String path : List.of("/v1/credit-notes", "/v1/debit-notes")) {
            api(key).header("Idempotency-Key", UUID.randomUUID().toString())
                    .body(Map.of(
                            "invoiceId",
                            ticket,
                            "concept",
                            path.contains("credit") ? "CANCELLATION" : "INTEREST",
                            "description",
                            "Error",
                            "lines",
                            List.of(line())))
                    .post(path)
                    .then()
                    .statusCode(404);
        }
    }

    private static Object[] row(UUID id) {
        return (Object[]) QuarkusTransaction.requiringNew()
                .call(() -> Panache.getEntityManager()
                        .createNativeQuery(
                                "SELECT document_type, pos::text, customer::text, prefix, number FROM billing.documents"
                                        + " WHERE id = :id",
                                Object[].class)
                        .setParameter("id", id)
                        .getSingleResult());
    }

    private static void posSoftware(String issuerId) {
        QuarkusTransaction.requiringNew()
                .run(() -> Panache.getEntityManager()
                        .createNativeQuery("""
                                INSERT INTO billing.issuer_software_credentials
                                    (id, issuer_id, software_id, pin_sealed, purpose)
                                SELECT gen_random_uuid(), issuer_id, software_id, pin_sealed, 'POS'
                                FROM billing.issuer_software_credentials WHERE issuer_id = :issuer AND active
                                """)
                        .setParameter("issuer", UUID.fromString(issuerId))
                        .executeUpdate());
    }

    private static void posRange(ConsoleUser user, String issuerId) {
        Map<String, Object> range = ConsoleFixtures.rangeRequest("EPOS");
        range.put("documentType", "POS_TICKET");
        range.remove("technicalKey");
        user.request()
                .body(range)
                .post("/console/issuers/" + issuerId + "/numbering-ranges")
                .then()
                .statusCode(200);
    }

    private static String sandboxKey() {
        ConsoleUser user = ConsoleUser.newOrganization();
        ConsoleFixtures.bootstrap(user, "Sandbox POS SAS");
        return key(user, "SANDBOX");
    }

    private static String key(ConsoleUser user, String environment) {
        return user.request()
                .body(Map.of("name", "POS", "environment", environment))
                .post("/console/api-keys")
                .then()
                .statusCode(200)
                .extract()
                .path("secret");
    }

    private static RequestSpecification api(String apiKey) {
        return given().header("Authorization", "Bearer " + apiKey).contentType(ContentType.JSON);
    }

    private static ValidatableResponse create(String key, Map<String, Object> body) {
        return api(key).header("Idempotency-Key", UUID.randomUUID().toString())
                .body(body)
                .post("/v1/pos-tickets")
                .then();
    }

    private static Map<String, Object> line() {
        return Map.of(
                "itemCode",
                "SKU-1",
                "description",
                "Café",
                "quantity",
                1,
                "unitPrice",
                100000,
                "taxes",
                List.of(Map.of("type", "IVA", "percent", 19)));
    }

    private static Map<String, Object> ticket() {
        return new HashMap<>(Map.of(
                "register",
                REGISTER,
                "payment",
                Map.of("method", "CASH", "meansCode", "10"),
                "lines",
                List.of(line())));
    }

    private static Map<String, Object> invoice() {
        Map<String, Object> invoice = ticket();
        invoice.remove("register");
        invoice.put(
                "customer",
                Map.of(
                        "personType", "NATURAL_PERSON",
                        "identificationType", "CITIZEN_ID",
                        "identificationNumber", "1020304050",
                        "legalName", "Carlos Gómez"));
        return invoice;
    }
}
