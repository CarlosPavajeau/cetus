package com.cantte.cetus.api.pos;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.nullValue;

import com.cantte.cetus.api.support.ConsoleFixtures;
import com.cantte.cetus.api.support.ConsoleUser;
import com.cantte.cetus.domain.dian.Hashing;
import com.cantte.cetus.domain.model.DocumentStatus;
import com.cantte.cetus.persistence.entity.DocumentEntity;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import io.restassured.path.json.JsonPath;
import io.restassured.response.ValidatableResponse;
import io.restassured.specification.RequestSpecification;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@QuarkusTest
class PosAdjustmentNoteResourceTest {

    @Test
    void aCancellationWithoutLinesCreditsTheWholeTicket() {
        String key = sandboxKey();
        JsonPath ticket = acceptedTicket(key);

        String id = create(key, cancellation(ticket.getString("id")))
                .statusCode(202)
                .body("status", equalTo("RECEIVED"))
                .body("number", equalTo("NAPS1"))
                .body("cude", nullValue())
                .body("qrUrl", nullValue())
                .body("posTicket.id", equalTo(ticket.getString("id")))
                .body("posTicket.number", equalTo(ticket.getString("number")))
                .body("posTicket.cude", equalTo(cude(ticket.getString("id"))))
                .body("concept", equalTo("CANCELLATION"))
                .body("description", equalTo("El cliente devolvió la compra"))
                .body("totals.payable", equalTo(238000.0f))
                .extract()
                .path("id");

        QuarkusTransaction.requiringNew().run(() -> {
            DocumentEntity note = DocumentEntity.findById(UUID.fromString(id));
            DocumentEntity sale = DocumentEntity.findById(UUID.fromString(ticket.getString("id")));
            assertThat(note.customer).isEqualTo(sale.customer);
            assertThat(note.payment).isEqualTo(sale.payment);
            assertThat(note.pos).isNull();
            assertThat(note.lines).hasSameSizeAs(sale.lines);
        });
        accept(UUID.fromString(id));
        api(key).get("/v1/pos-adjustment-notes/" + id)
                .then()
                .statusCode(200)
                .body("status", equalTo("ACCEPTED"))
                .body("qrUrl", endsWith("documentkey=" + cude(id)));
    }

    @Test
    void notesCannotCreditMoreThanTheTicketAndARejectedOneFreesItsAmount() {
        String key = sandboxKey();
        String ticket = acceptedTicket(key).getString("id");

        String partial =
                create(key, partial(ticket, 1)).statusCode(202).extract().path("id");
        create(key, partial(ticket, 2))
                .statusCode(422)
                .body("code", equalTo("adjustment_note_exceeds_balance"))
                .body("detail", containsString("119000"));
        setStatus(partial, DocumentStatus.REJECTED);

        create(key, partial(ticket, 2)).statusCode(202);
    }

    @Test
    void theConsoleShowsTheNotesOfATicketAndWhatIsLeftToCredit() {
        ConsoleUser user = ConsoleUser.newOrganization();
        String key = sandboxKey(user);
        String ticket = acceptedTicket(key).getString("id");
        String note = create(key, partial(ticket, 1)).statusCode(202).extract().path("id");

        user.request()
                .get("/console/documents/" + ticket)
                .then()
                .statusCode(200)
                .body("creditNotes.id", equalTo(List.of(note)))
                .body("creditNotes[0].concept", equalTo("PARTIAL_RETURN"))
                .body("debitNotes.size()", equalTo(0))
                .body("balance", equalTo(119000.0f));
        user.request()
                .get("/console/documents/" + note)
                .then()
                .statusCode(200)
                .body("invoice.id", equalTo(ticket))
                .body("creditNotes.size()", equalTo(0))
                .body("balance", nullValue());
    }

    @Test
    void twoNotesAtOnceCannotCreditTheSameTicketTwice() throws Exception {
        String key = sandboxKey();
        String ticket = acceptedTicket(key).getString("id");

        Callable<Integer> cancel =
                () -> create(key, cancellation(ticket)).extract().statusCode();
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(cancel);
            var second = pool.submit(cancel);
            assertThat(List.of(first.get(), second.get())).containsExactlyInAnyOrder(202, 422);
        }
    }

    @Test
    void onlyAcceptedTicketsCanBeAdjusted() {
        String key = sandboxKey();
        String ticket =
                create(key, "pos-tickets", ticket()).statusCode(202).extract().path("id");

        create(key, cancellation(ticket)).statusCode(422).body("code", equalTo("pos_ticket_not_accepted"));
    }

    @Test
    void invoicesAndNotesAreNotTickets() {
        String key = sandboxKey();
        Map<String, Object> invoice = ticket();
        invoice.remove("register");
        invoice.put(
                "customer",
                Map.of(
                        "personType", "NATURAL_PERSON",
                        "identificationType", "CITIZEN_ID",
                        "identificationNumber", "1020304050",
                        "legalName", "Carlos Gómez"));
        String invoiceId =
                create(key, "invoices", invoice).statusCode(202).extract().path("id");
        accept(UUID.fromString(invoiceId));
        String ticket = acceptedTicket(key).getString("id");
        String note = create(key, partial(ticket, 1)).statusCode(202).extract().path("id");
        accept(UUID.fromString(note));

        create(key, cancellation(invoiceId)).statusCode(404);
        create(key, cancellation(note)).statusCode(404);
        create(key, cancellation(UUID.randomUUID().toString())).statusCode(404);
        api(key).get("/v1/pos-adjustment-notes/" + ticket).then().statusCode(404);
        api(key).get("/v1/pos-tickets/" + note).then().statusCode(404);
        api(key).get("/v1/credit-notes/" + note).then().statusCode(404);
    }

    @ParameterizedTest
    @ValueSource(strings = {"PARTIAL_RETURN", "REBATE", "PRICE_ADJUSTMENT", "OTHER"})
    void otherConceptsNeedLines(String concept) {
        String key = sandboxKey();
        Map<String, Object> request = cancellation(acceptedTicket(key).getString("id"));
        request.put("concept", concept);

        create(key, request).statusCode(422).body("code", equalTo("adjustment_note_lines_required"));
        request.put("lines", List.of(line(1)));
        create(key, request).statusCode(202).body("concept", equalTo(concept));
    }

    @Test
    void theRequestIsChecked() {
        String key = sandboxKey();
        for (String field : List.of("posTicketId", "concept", "description")) {
            Map<String, Object> request = cancellation(UUID.randomUUID().toString());
            request.remove(field);
            create(key, request).statusCode(400).body("errors.field", hasItem(field));
        }
        Map<String, Object> request = cancellation(UUID.randomUUID().toString());
        request.put("concept", "VOLUME_DISCOUNT");
        create(key, request).statusCode(400);
    }

    @Test
    void aRetryWithTheSameKeyReturnsTheSameNote() {
        String key = sandboxKey();
        Map<String, Object> request = cancellation(acceptedTicket(key).getString("id"));
        String idempotencyKey = UUID.randomUUID().toString();

        String first = send(key, idempotencyKey, "pos-adjustment-notes", request)
                .statusCode(202)
                .extract()
                .path("id");
        String second = send(key, idempotencyKey, "pos-adjustment-notes", request)
                .statusCode(202)
                .header("Idempotent-Replayed", "true")
                .extract()
                .path("id");

        assertThat(second).isEqualTo(first);
    }

    private static JsonPath acceptedTicket(String key) {
        JsonPath ticket =
                create(key, "pos-tickets", ticket()).statusCode(202).extract().jsonPath();
        accept(UUID.fromString(ticket.getString("id")));
        return ticket;
    }

    private static void accept(UUID id) {
        QuarkusTransaction.requiringNew()
                .run(() -> DocumentEntity.update(
                        "status = ?1, cufe = ?2 where id = ?3",
                        DocumentStatus.ACCEPTED,
                        Hashing.sha384Hex(id.toString()),
                        id));
    }

    private static void setStatus(String id, DocumentStatus status) {
        QuarkusTransaction.requiringNew()
                .run(() -> DocumentEntity.update("status = ?1 where id = ?2", status, UUID.fromString(id)));
    }

    private static String cude(String id) {
        return QuarkusTransaction.requiringNew()
                .call(() -> DocumentEntity.<DocumentEntity>findById(UUID.fromString(id)).cufe);
    }

    private static Map<String, Object> cancellation(String ticketId) {
        return new HashMap<>(Map.of(
                "posTicketId", ticketId, "concept", "CANCELLATION", "description", "El cliente devolvió la compra"));
    }

    private static Map<String, Object> partial(String ticketId, int quantity) {
        Map<String, Object> request = cancellation(ticketId);
        request.put("concept", "PARTIAL_RETURN");
        request.put("lines", List.of(line(quantity)));
        return request;
    }

    private static Map<String, Object> ticket() {
        return new HashMap<>(Map.of(
                "register",
                Map.of("plate", "CAJA-1", "location", "Centro", "cashier", "Ana", "saleCode", "V-1"),
                "payment",
                Map.of("method", "CASH", "meansCode", "10"),
                "lines",
                List.of(line(2))));
    }

    private static Map<String, Object> line(int quantity) {
        return Map.of(
                "itemCode",
                "SKU-1",
                "description",
                "Café",
                "quantity",
                quantity,
                "unitPrice",
                100000,
                "taxes",
                List.of(Map.of("type", "IVA", "percent", 19)));
    }

    private static ValidatableResponse create(String key, Map<String, Object> request) {
        return create(key, "pos-adjustment-notes", request);
    }

    private static ValidatableResponse create(String key, String path, Map<String, Object> request) {
        return send(key, UUID.randomUUID().toString(), path, request);
    }

    private static ValidatableResponse send(
            String key, String idempotencyKey, String path, Map<String, Object> request) {
        return api(key).header("Idempotency-Key", idempotencyKey)
                .body(request)
                .post("/v1/" + path)
                .then();
    }

    private static RequestSpecification api(String key) {
        return given().header("Authorization", "Bearer " + key).contentType(ContentType.JSON);
    }

    private static String sandboxKey() {
        return sandboxKey(ConsoleUser.newOrganization());
    }

    private static String sandboxKey(ConsoleUser user) {
        ConsoleFixtures.bootstrap(user, "Notas POS SAS");
        return user.request()
                .body(Map.of("name", "POS", "environment", "SANDBOX"))
                .post("/console/api-keys")
                .then()
                .statusCode(200)
                .extract()
                .path("secret");
    }
}
