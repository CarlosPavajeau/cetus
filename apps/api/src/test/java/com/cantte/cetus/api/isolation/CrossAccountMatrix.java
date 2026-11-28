package com.cantte.cetus.api.isolation;

import com.cantte.cetus.api.support.ConsoleFixtures;
import com.cantte.cetus.api.support.TwoAccounts.Tenant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiFunction;

/**
 * Every operation of /v1 and /console that takes an ID, called by one account with another's IDs. An entry builds
 * its call from the caller and the target: the test makes it once with the other account as target, and expects
 * {@link #expect}, and once with the caller's own resources, and expects it to reach them.
 */
final class CrossAccountMatrix {

    enum Caller {
        API_KEY,
        CONSOLE
    }

    /** The status and problem code expected; {@code body} has JSON paths with the values they must hold. */
    record Expect(int status, String code, Map<String, Object> body) {

        Expect(int status, String code) {
            this(status, code, Map.of());
        }
    }

    record Call(String path, Map<String, Object> query, Object body) {

        static Call to(String path) {
            return new Call(path, Map.of(), null);
        }

        Call query(String name, Object value) {
            Map<String, Object> query = new LinkedHashMap<>(this.query);
            query.put(name, value);
            return new Call(path, query, body);
        }

        Call body(Object body) {
            return new Call(path, query, body);
        }
    }

    /**
     * {@code operation} is the method and the OpenAPI path; {@code variant} tells apart two entries of one operation.
     * {@code call} takes the caller and the target.
     */
    record Entry(
            String operation, String variant, Caller caller, BiFunction<Tenant, Tenant, Call> call, Expect expect) {

        String method() {
            return operation.substring(0, operation.indexOf(' '));
        }

        String label() {
            return variant.isEmpty() ? operation : operation + " (" + variant + ")";
        }
    }

    static final Expect NOT_FOUND = new Expect(404, "not_found");

    /** Operations with an ID that no account owns, each with the reason. */
    static final Map<String, String> EXEMPT = Map.of(
            "GET /console/certificate-uploads/{token}", "The token is the credential: whoever holds the link uses it",
            "PUT /console/certificate-uploads/{token}", "The token is the credential: whoever holds the link uses it",
            "GET /console/contact-verifications/{token}", "The token is the credential, sent to the address",
            "POST /console/contact-verifications/{token}", "The token is the credential, sent to the address",
            "PUT /console/contacts/{category}", "The category is an enum; the account comes from the session",
            "DELETE /console/contacts/{category}/pending",
                    "The category is an enum; the account comes from the session",
            "POST /console/contacts/{category}/verification",
                    "The category is an enum; the account comes from the session");

    private static final List<Entry> ENTRIES = entries();

    private CrossAccountMatrix() {}

    static List<Entry> all() {
        return ENTRIES;
    }

    private static List<Entry> entries() {
        List<Entry> entries = new ArrayList<>();
        Builder api = new Builder(entries, Caller.API_KEY);
        Builder console = new Builder(entries, Caller.CONSOLE);

        api.add(
                "POST /v1/invoices",
                (self, t) -> Call.to("/v1/invoices").body(invoice(t.issuerId())),
                new Expect(422, "issuer_not_found"));
        api.add("GET /v1/invoices/{id}", (self, t) -> Call.to("/v1/invoices/" + t.invoiceId()), NOT_FOUND);
        api.add(
                "GET /v1/invoices/{id}/files/{file}",
                (self, t) -> Call.to("/v1/invoices/" + t.invoiceId() + "/files/xml"),
                NOT_FOUND);
        api.add(
                "POST /v1/credit-notes",
                (self, t) -> Call.to("/v1/credit-notes").body(note(t.invoiceId(), "PARTIAL_RETURN")),
                NOT_FOUND);
        api.add("GET /v1/credit-notes/{id}", (self, t) -> Call.to("/v1/credit-notes/" + t.creditNoteId()), NOT_FOUND);
        api.add(
                "GET /v1/credit-notes/{id}/files/{file}",
                (self, t) -> Call.to("/v1/credit-notes/" + t.creditNoteId() + "/files/xml"),
                NOT_FOUND);
        api.add(
                "POST /v1/debit-notes",
                (self, t) -> Call.to("/v1/debit-notes").body(note(t.invoiceId(), "INTEREST")),
                NOT_FOUND);
        api.add("GET /v1/debit-notes/{id}", (self, t) -> Call.to("/v1/debit-notes/" + t.debitNoteId()), NOT_FOUND);
        api.add(
                "GET /v1/debit-notes/{id}/files/{file}",
                (self, t) -> Call.to("/v1/debit-notes/" + t.debitNoteId() + "/files/xml"),
                NOT_FOUND);
        api.add("GET /v1/issuers/{id}", (self, t) -> Call.to("/v1/issuers/" + t.issuerId()), NOT_FOUND);
        api.add("GET /v1/customers/{id}", (self, t) -> Call.to("/v1/customers/" + t.customerId()), NOT_FOUND);
        api.add(
                "PUT /v1/customers/{id}",
                (self, t) -> Call.to("/v1/customers/" + t.customerId()).body(customer("Cliente Cambiado SAS")),
                NOT_FOUND);
        api.add("GET /v1/products/{id}", (self, t) -> Call.to("/v1/products/" + t.productId()), NOT_FOUND);
        api.add(
                "PUT /v1/products/{id}",
                (self, t) -> Call.to("/v1/products/" + t.productId()).body(product("CAMBIO-1")),
                NOT_FOUND);

        console.add("GET /console/issuers/{id}", (self, t) -> Call.to("/console/issuers/" + t.issuerId()), NOT_FOUND);
        console.add(
                "PUT /console/issuers/{id}",
                (self, t) -> Call.to("/console/issuers/" + t.issuerId()).body(issuerUpdate()),
                NOT_FOUND);
        console.add(
                "PUT /console/issuers/{id}/software",
                (self, t) -> Call.to("/console/issuers/" + t.issuerId() + "/software")
                        .body(Map.of(
                                "softwareId",
                                ConsoleFixtures.SOFTWARE_ID,
                                "pin",
                                ConsoleFixtures.PIN,
                                "testSetId",
                                UUID.randomUUID().toString())),
                NOT_FOUND);
        console.add(
                "PUT /console/issuers/{id}/certificate",
                (self, t) -> Call.to("/console/issuers/" + t.issuerId() + "/certificate")
                        .body(Map.of(
                                "pkcs12Base64",
                                ConsoleFixtures.certificateBase64(),
                                "password",
                                ConsoleFixtures.CERTIFICATE_PASSWORD)),
                NOT_FOUND);
        console.add(
                "GET /console/issuers/{id}/numbering-ranges",
                (self, t) -> Call.to("/console/issuers/" + t.issuerId() + "/numbering-ranges"),
                NOT_FOUND);
        console.add(
                "POST /console/issuers/{id}/numbering-ranges",
                (self, t) -> Call.to("/console/issuers/" + t.issuerId() + "/numbering-ranges")
                        .body(ConsoleFixtures.rangeRequest("SETX")),
                NOT_FOUND);
        for (String action : List.of("verification", "technical-key-from-dian")) {
            String operation = "POST /console/issuers/{id}/numbering-ranges/{rangeId}/" + action;
            console.add(
                    operation,
                    (self, t) -> Call.to(
                            "/console/issuers/" + t.issuerId() + "/numbering-ranges/" + t.rangeId() + "/" + action),
                    NOT_FOUND);
            console.add(
                    operation,
                    "own issuer",
                    (self, t) -> Call.to(
                            "/console/issuers/" + self.issuerId() + "/numbering-ranges/" + t.rangeId() + "/" + action),
                    NOT_FOUND);
        }
        console.add(
                "POST /console/issuers/{id}/promote",
                (self, t) -> Call.to("/console/issuers/" + t.issuerId() + "/promote"),
                NOT_FOUND);

        console.add(
                "GET /console/documents",
                "issuerId",
                (self, t) -> Call.to("/console/documents").query("issuerId", t.issuerId()),
                new Expect(200, null, Map.of("items.size()", 0)));
        console.add(
                "GET /console/documents",
                "batchId",
                (self, t) -> Call.to("/console/documents").query("batchId", t.batchId()),
                new Expect(200, null, Map.of("items.size()", 0)));
        console.add(
                "POST /console/documents/invoices",
                (self, t) -> Call.to("/console/documents/invoices").body(invoice(t.issuerId())),
                NOT_FOUND);
        console.add(
                "GET /console/documents/{id}", (self, t) -> Call.to("/console/documents/" + t.invoiceId()), NOT_FOUND);
        console.add(
                "GET /console/documents/{id}/files/{file}",
                (self, t) -> Call.to("/console/documents/" + t.invoiceId() + "/files/xml"),
                NOT_FOUND);
        console.add(
                "POST /console/documents/{id}/credit-notes",
                (self, t) -> Call.to("/console/documents/" + t.invoiceId() + "/credit-notes")
                        .body(noteLines("PARTIAL_RETURN")),
                NOT_FOUND);
        console.add(
                "POST /console/documents/{id}/debit-notes",
                (self, t) -> Call.to("/console/documents/" + t.invoiceId() + "/debit-notes")
                        .body(noteLines("INTEREST")),
                NOT_FOUND);
        console.add(
                "POST /console/documents/{id}/deliveries",
                (self, t) -> Call.to("/console/documents/" + t.invoiceId() + "/deliveries")
                        .body(Map.of("email", "otro@cliente.test")),
                NOT_FOUND);
        console.add(
                "POST /console/documents/{id}/cancellation",
                (self, t) -> Call.to("/console/documents/" + t.invoiceId() + "/cancellation")
                        .body(Map.of("description", "Error en el valor")),
                NOT_FOUND);

        console.add(
                "POST /console/document-batches",
                (self, t) -> Call.to("/console/document-batches")
                        .body(Map.of("issuerId", t.issuerId().toString(), "items", List.of(batchItem()))),
                NOT_FOUND);
        console.add(
                "GET /console/document-batches/same-file",
                (self, t) -> Call.to("/console/document-batches/same-file")
                        .query("issuerId", t.issuerId())
                        .query("fileSha256", "b".repeat(64)),
                NOT_FOUND);
        console.add(
                "GET /console/document-batches/{id}",
                (self, t) -> Call.to("/console/document-batches/" + t.batchId()),
                NOT_FOUND);
        console.add(
                "GET /console/document-batches/{id}/documents",
                (self, t) -> Call.to("/console/document-batches/" + t.batchId() + "/documents"),
                NOT_FOUND);
        console.add(
                "GET /console/document-batches/{id}/result.csv",
                (self, t) -> Call.to("/console/document-batches/" + t.batchId() + "/result.csv"),
                NOT_FOUND);
        console.add(
                "DELETE /console/document-batches/senders/{userId}",
                (self, t) ->
                        Call.to("/console/document-batches/senders/" + t.user().userId()),
                new Expect(204, null));

        console.add(
                "GET /console/metrics",
                (self, t) -> Call.to("/console/metrics")
                        .query("issuerId", t.issuerId())
                        .query("from", LocalDate.now().minusDays(7).toString())
                        .query("to", LocalDate.now().plusDays(1).toString()),
                new Expect(200, null, Map.of("totals.total", 0)));
        console.add(
                "GET /console/alerts",
                (self, t) -> Call.to("/console/alerts").query("issuerId", t.issuerId()),
                new Expect(200, null));

        console.add("GET /console/api-keys/{id}", (self, t) -> Call.to("/console/api-keys/" + t.apiKeyId()), NOT_FOUND);
        console.add(
                "GET /console/audit-log/{id}",
                (self, t) -> Call.to("/console/audit-log/" + t.auditEntryId()),
                NOT_FOUND);
        console.add(
                "GET /console/customers/{id}", (self, t) -> Call.to("/console/customers/" + t.customerId()), NOT_FOUND);
        console.add(
                "PUT /console/customers/{id}",
                (self, t) -> Call.to("/console/customers/" + t.customerId()).body(customer("Cliente Cambiado SAS")),
                NOT_FOUND);
        console.add(
                "GET /console/products/{id}", (self, t) -> Call.to("/console/products/" + t.productId()), NOT_FOUND);
        console.add(
                "PUT /console/products/{id}",
                (self, t) -> Call.to("/console/products/" + t.productId()).body(product("CAMBIO-2")),
                NOT_FOUND);

        console.add(
                "GET /console/webhook-endpoints/{id}",
                (self, t) -> Call.to("/console/webhook-endpoints/" + t.endpointId()),
                NOT_FOUND);
        console.add(
                "GET /console/webhook-endpoints/{id}/deliveries",
                (self, t) -> Call.to("/console/webhook-endpoints/" + t.endpointId() + "/deliveries"),
                NOT_FOUND);
        console.add(
                "POST /console/webhook-endpoints/{id}/deliveries/{deliveryId}/retry",
                (self, t) -> Call.to("/console/webhook-endpoints/" + t.endpointId() + "/deliveries/"
                        + t.webhookDeliveryId() + "/retry"),
                NOT_FOUND);
        console.add(
                "POST /console/webhook-endpoints/{id}/deliveries/{deliveryId}/retry",
                "own endpoint",
                (self, t) -> Call.to("/console/webhook-endpoints/" + self.endpointId() + "/deliveries/"
                        + t.webhookDeliveryId() + "/retry"),
                NOT_FOUND);

        console.add(
                "POST /console/orders",
                (self, t) -> Call.to("/console/orders").body(Map.of("planVersionId", t.packageVersionId())),
                new Expect(422, "plan_version_not_offered"));
        console.add(
                "PUT /console/subscription/plan-next",
                (self, t) -> Call.to("/console/subscription/plan-next")
                        .body(Map.of("planVersionId", t.subscriptionVersionId())),
                new Expect(422, "plan_version_not_offered"));
        console.add("GET /console/orders/{id}", (self, t) -> Call.to("/console/orders/" + t.orderId()), NOT_FOUND);
        console.add(
                "GET /console/orders/{id}/invoice/files/{file}",
                (self, t) -> Call.to("/console/orders/" + t.orderId() + "/invoice/files/pdf"),
                NOT_FOUND);
        console.add(
                "GET /console/orders/{id}/credit-notes/{documentId}/files/{file}",
                (self, t) ->
                        Call.to("/console/orders/" + t.orderId() + "/credit-notes/" + t.creditNoteId() + "/files/xml"),
                NOT_FOUND);
        console.add(
                "GET /console/orders/{id}/credit-notes/{documentId}/files/{file}",
                "own order",
                (self, t) -> Call.to(
                        "/console/orders/" + self.orderId() + "/credit-notes/" + t.creditNoteId() + "/files/xml"),
                NOT_FOUND);
        console.add(
                "POST /console/orders/{id}/charge",
                (self, t) -> Call.to("/console/orders/" + t.orderId() + "/charge"),
                NOT_FOUND);

        console.add(
                "POST /console/support-tickets",
                (self, t) -> Call.to("/console/support-tickets")
                        .body(Map.of("message", "Ayuda", "priority", "LOW", "issuerId", t.issuerId())),
                NOT_FOUND);

        // Destructive operations last: the call that reaches the caller's own resources removes them.
        api.add("DELETE /v1/customers/{id}", (self, t) -> Call.to("/v1/customers/" + t.customerSpareId()), NOT_FOUND);
        api.add("DELETE /v1/products/{id}", (self, t) -> Call.to("/v1/products/" + t.productSpareId()), NOT_FOUND);
        console.add(
                "DELETE /console/customers/{id}",
                (self, t) -> Call.to("/console/customers/" + t.customerId()),
                NOT_FOUND);
        console.add(
                "DELETE /console/products/{id}", (self, t) -> Call.to("/console/products/" + t.productId()), NOT_FOUND);
        console.add(
                "DELETE /console/api-keys/{id}", (self, t) -> Call.to("/console/api-keys/" + t.apiKeyId()), NOT_FOUND);
        console.add(
                "DELETE /console/webhook-endpoints/{id}",
                (self, t) -> Call.to("/console/webhook-endpoints/" + t.endpointId()),
                NOT_FOUND);
        console.add(
                "POST /console/webhook-endpoints/{id}/enable",
                (self, t) -> Call.to("/console/webhook-endpoints/" + t.endpointId() + "/enable")
                        .body(Map.of("redeliver", true)),
                NOT_FOUND);
        return List.copyOf(entries);
    }

    private record Builder(List<Entry> entries, Caller caller) {

        void add(String operation, BiFunction<Tenant, Tenant, Call> call, Expect expect) {
            add(operation, "", call, expect);
        }

        void add(String operation, String variant, BiFunction<Tenant, Tenant, Call> call, Expect expect) {
            entries.add(new Entry(operation, variant, caller, call, expect));
        }
    }

    private static Map<String, Object> invoice(UUID issuerId) {
        return Map.of(
                "issuerId",
                issuerId.toString(),
                "customer",
                Map.of(
                        "personType", "NATURAL_PERSON",
                        "identificationType", "CITIZEN_ID",
                        "identificationNumber", "1020304050",
                        "legalName", "Consumidor Final"),
                "payment",
                Map.of("method", "CASH", "meansCode", "10"),
                "lines",
                List.of(line()));
    }

    private static Map<String, Object> note(UUID invoiceId, String concept) {
        Map<String, Object> note = new HashMap<>(noteLines(concept));
        note.put("invoiceId", invoiceId.toString());
        return note;
    }

    private static Map<String, Object> noteLines(String concept) {
        return Map.of("concept", concept, "description", "Ajuste", "lines", List.of(line()));
    }

    private static Map<String, Object> line() {
        return Map.of(
                "itemCode", "SERV-1", "description", "Servicio", "quantity", 1, "unitPrice", 1000, "taxes", List.of());
    }

    private static Map<String, Object> customer(String legalName) {
        return Map.of(
                "personType", "LEGAL_ENTITY",
                "identificationType", "NIT",
                "identificationNumber", "900888777",
                "legalName", legalName,
                "taxScheme", "IVA");
    }

    private static Map<String, Object> product(String code) {
        return Map.of("code", code, "description", "Servicio cambiado", "unitPrice", 2000);
    }

    private static Map<String, Object> issuerUpdate() {
        Map<String, Object> request = new HashMap<>(ConsoleFixtures.issuerRequest("900100299", "TEST"));
        request.remove("nit");
        request.remove("environment");
        request.put("legalName", "Emisor Cambiado SAS");
        return request;
    }

    private static Map<String, Object> batchItem() {
        return Map.of(
                "reference",
                "X-1",
                "customer",
                Map.of(
                        "personType", "LEGAL_ENTITY",
                        "identificationType", "NIT",
                        "identificationNumber", "900999999",
                        "legalName", "Cliente Lote SAS",
                        "taxScheme", "IVA"),
                "payment",
                Map.of("method", "CASH", "meansCode", "10"),
                "lines",
                List.of(Map.of("description", "Servicio", "quantity", 1, "unitPrice", 1000)));
    }
}
