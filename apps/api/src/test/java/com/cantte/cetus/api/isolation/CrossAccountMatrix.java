package com.cantte.cetus.api.isolation;

import com.cantte.cetus.api.support.ConsoleFixtures;
import com.cantte.cetus.api.support.TwoAccounts;
import com.cantte.cetus.api.support.TwoAccounts.Tenant;
import com.cantte.cetus.domain.dian.DianTime;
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
     * {@code call} takes the caller and the target. {@code filterOnly} names why the ID only narrows the caller's own
     * data, so there is no resource of its own to reach: the call on the caller's resources is not checked.
     */
    record Entry(
            String operation,
            String variant,
            Caller caller,
            BiFunction<Tenant, Tenant, Call> call,
            Expect expect,
            String filterOnly) {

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
                    "The category is an enum; the account comes from the session",
            "GET /console/public/lead-confirmations/{token}",
                    "The token is the credential, sent to the address; a lead has no account",
            "POST /console/public/lead-confirmations/{token}",
                    "The token is the credential, sent to the address; a lead has no account");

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
                (self, target) -> Call.to("/v1/invoices").body(invoice(target.issuerId())),
                new Expect(422, "issuer_not_found"));
        api.add(
                "POST /v1/invoices/validate",
                (self, target) -> Call.to("/v1/invoices/validate").body(invoice(target.issuerId())),
                new Expect(200, null, Map.of("findings[0].code", "issuer_not_found", "valid", false)));
        api.add("GET /v1/invoices/{id}", (self, target) -> Call.to("/v1/invoices/" + target.invoiceId()), NOT_FOUND);
        api.add(
                "GET /v1/invoices/{id}/files/{file}",
                (self, target) -> Call.to("/v1/invoices/" + target.invoiceId() + "/files/xml"),
                NOT_FOUND);
        api.add(
                "POST /v1/credit-notes",
                (self, target) -> Call.to("/v1/credit-notes").body(note(target.invoiceId(), "PARTIAL_RETURN")),
                NOT_FOUND);
        api.add(
                "POST /v1/credit-notes/validate",
                (self, target) -> Call.to("/v1/credit-notes/validate").body(note(target.invoiceId(), "PARTIAL_RETURN")),
                new Expect(200, null, Map.of("findings[0].code", "not_found", "valid", false)));
        api.add(
                "GET /v1/credit-notes/{id}",
                (self, target) -> Call.to("/v1/credit-notes/" + target.creditNoteId()),
                NOT_FOUND);
        api.add(
                "GET /v1/credit-notes/{id}/files/{file}",
                (self, target) -> Call.to("/v1/credit-notes/" + target.creditNoteId() + "/files/xml"),
                NOT_FOUND);
        api.add(
                "POST /v1/debit-notes",
                (self, target) -> Call.to("/v1/debit-notes").body(note(target.invoiceId(), "INTEREST")),
                NOT_FOUND);
        api.add(
                "POST /v1/debit-notes/validate",
                (self, target) -> Call.to("/v1/debit-notes/validate").body(note(target.invoiceId(), "INTEREST")),
                new Expect(200, null, Map.of("findings[0].code", "not_found", "valid", false)));
        api.add(
                "GET /v1/debit-notes/{id}",
                (self, target) -> Call.to("/v1/debit-notes/" + target.debitNoteId()),
                NOT_FOUND);
        api.add(
                "GET /v1/debit-notes/{id}/files/{file}",
                (self, target) -> Call.to("/v1/debit-notes/" + target.debitNoteId() + "/files/xml"),
                NOT_FOUND);
        api.add(
                "POST /v1/pos-tickets",
                (self, target) -> Call.to("/v1/pos-tickets").body(TwoAccounts.posTicketRequest(target.issuerId())),
                new Expect(422, "issuer_not_found"));
        api.add(
                "GET /v1/pos-tickets/{id}",
                (self, target) -> Call.to("/v1/pos-tickets/" + target.posTicketId()),
                NOT_FOUND);
        api.add(
                "GET /v1/pos-tickets/{id}/files/{file}",
                (self, target) -> Call.to("/v1/pos-tickets/" + target.posTicketId() + "/files/xml"),
                NOT_FOUND);
        api.add(
                "POST /v1/pos-adjustment-notes",
                (self, target) -> Call.to("/v1/pos-adjustment-notes")
                        .body(TwoAccounts.posAdjustmentNoteRequest(target.posTicketId())),
                NOT_FOUND);
        api.add(
                "GET /v1/pos-adjustment-notes/{id}",
                (self, target) -> Call.to("/v1/pos-adjustment-notes/" + target.posAdjustmentNoteId()),
                NOT_FOUND);
        api.add(
                "GET /v1/pos-adjustment-notes/{id}/files/{file}",
                (self, target) -> Call.to("/v1/pos-adjustment-notes/" + target.posAdjustmentNoteId() + "/files/xml"),
                NOT_FOUND);
        api.add("GET /v1/issuers/{id}", (self, target) -> Call.to("/v1/issuers/" + target.issuerId()), NOT_FOUND);
        api.add("GET /v1/customers/{id}", (self, target) -> Call.to("/v1/customers/" + target.customerId()), NOT_FOUND);
        api.add(
                "PUT /v1/customers/{id}",
                (self, target) ->
                        Call.to("/v1/customers/" + target.customerId()).body(customer("Cliente Cambiado SAS")),
                NOT_FOUND);
        api.add("GET /v1/products/{id}", (self, target) -> Call.to("/v1/products/" + target.productId()), NOT_FOUND);
        api.add(
                "PUT /v1/products/{id}",
                (self, target) -> Call.to("/v1/products/" + target.productId()).body(product("CAMBIO-1")),
                NOT_FOUND);

        console.add(
                "GET /console/issuers/{id}",
                (self, target) -> Call.to("/console/issuers/" + target.issuerId()),
                NOT_FOUND);
        console.add(
                "PUT /console/issuers/{id}",
                (self, target) ->
                        Call.to("/console/issuers/" + target.issuerId()).body(issuerUpdate()),
                NOT_FOUND);
        console.add(
                "PUT /console/issuers/{id}/software",
                (self, target) -> Call.to("/console/issuers/" + target.issuerId() + "/software")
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
                (self, target) -> Call.to("/console/issuers/" + target.issuerId() + "/certificate")
                        .body(Map.of(
                                "pkcs12Base64",
                                ConsoleFixtures.certificateBase64(),
                                "password",
                                ConsoleFixtures.CERTIFICATE_PASSWORD)),
                NOT_FOUND);
        console.add(
                "GET /console/issuers/{id}/numbering-ranges",
                (self, target) -> Call.to("/console/issuers/" + target.issuerId() + "/numbering-ranges"),
                NOT_FOUND);
        console.add(
                "POST /console/issuers/{id}/numbering-ranges",
                (self, target) -> Call.to("/console/issuers/" + target.issuerId() + "/numbering-ranges")
                        .body(ConsoleFixtures.rangeRequest("SETX")),
                NOT_FOUND);
        for (String action : List.of("verification", "technical-key-from-dian")) {
            String operation = "POST /console/issuers/{id}/numbering-ranges/{rangeId}/" + action;
            console.add(
                    operation,
                    (self, target) -> Call.to("/console/issuers/" + target.issuerId() + "/numbering-ranges/"
                            + target.rangeId() + "/" + action),
                    NOT_FOUND);
            console.add(
                    operation,
                    "own issuer",
                    (self, target) -> Call.to("/console/issuers/" + self.issuerId() + "/numbering-ranges/"
                            + target.rangeId() + "/" + action),
                    NOT_FOUND);
        }
        console.add(
                "GET /console/issuers/{id}/dian-ranges",
                (self, target) -> Call.to("/console/issuers/" + target.issuerId() + "/dian-ranges"),
                NOT_FOUND);
        console.add(
                "POST /console/issuers/{id}/dian-ranges",
                (self, target) -> Call.to("/console/issuers/" + target.issuerId() + "/dian-ranges"),
                NOT_FOUND);
        console.add(
                "POST /console/issuers/{id}/promote",
                (self, target) -> Call.to("/console/issuers/" + target.issuerId() + "/promote"),
                NOT_FOUND);

        console.add(
                "GET /console/documents",
                "issuerId",
                (self, target) -> Call.to("/console/documents").query("issuerId", target.issuerId()),
                new Expect(200, null, Map.of("items.size()", 0)));
        console.add(
                "GET /console/documents",
                "batchId",
                (self, target) -> Call.to("/console/documents").query("batchId", target.batchId()),
                new Expect(200, null, Map.of("items.size()", 0)));
        console.add(
                "POST /console/documents/invoices",
                (self, target) -> Call.to("/console/documents/invoices").body(invoice(target.issuerId())),
                NOT_FOUND);
        console.add(
                "GET /console/documents/{id}",
                (self, target) -> Call.to("/console/documents/" + target.invoiceId()),
                NOT_FOUND);
        console.add(
                "GET /console/documents/{id}/files/{file}",
                (self, target) -> Call.to("/console/documents/" + target.invoiceId() + "/files/xml"),
                NOT_FOUND);
        console.add(
                "POST /console/documents/{id}/credit-notes",
                (self, target) -> Call.to("/console/documents/" + target.invoiceId() + "/credit-notes")
                        .body(noteLines("PARTIAL_RETURN")),
                NOT_FOUND);
        console.add(
                "POST /console/documents/{id}/debit-notes",
                (self, target) -> Call.to("/console/documents/" + target.invoiceId() + "/debit-notes")
                        .body(noteLines("INTEREST")),
                NOT_FOUND);
        console.add(
                "POST /console/documents/{id}/deliveries",
                (self, target) -> Call.to("/console/documents/" + target.invoiceId() + "/deliveries")
                        .body(Map.of("email", "otro@cliente.test")),
                NOT_FOUND);
        console.add(
                "POST /console/documents/{id}/cancellation",
                (self, target) -> Call.to("/console/documents/" + target.invoiceId() + "/cancellation")
                        .body(Map.of("description", "Error en el valor")),
                NOT_FOUND);

        api.add(
                "POST /v1/invoice-batches",
                (self, target) -> Call.to("/v1/invoice-batches")
                        .body(Map.of("issuerId", target.issuerId().toString(), "items", List.of(batchItem()))),
                new Expect(422, "issuer_not_found"));
        api.add(
                "GET /v1/invoice-batches/{id}",
                (self, target) -> Call.to("/v1/invoice-batches/" + target.batchId()),
                NOT_FOUND);
        api.add(
                "GET /v1/invoice-batches/{id}/documents",
                (self, target) -> Call.to("/v1/invoice-batches/" + target.batchId() + "/documents"),
                NOT_FOUND);

        console.add(
                "POST /console/document-batches",
                (self, target) -> Call.to("/console/document-batches")
                        .body(Map.of("issuerId", target.issuerId().toString(), "items", List.of(batchItem()))),
                NOT_FOUND);
        console.add(
                "GET /console/document-batches/same-file",
                (self, target) -> Call.to("/console/document-batches/same-file")
                        .query("issuerId", target.issuerId())
                        .query("fileSha256", "b".repeat(64)),
                NOT_FOUND);
        console.add(
                "GET /console/document-batches/{id}",
                (self, target) -> Call.to("/console/document-batches/" + target.batchId()),
                NOT_FOUND);
        console.add(
                "GET /console/document-batches/{id}/documents",
                (self, target) -> Call.to("/console/document-batches/" + target.batchId() + "/documents"),
                NOT_FOUND);
        console.add(
                "GET /console/document-batches/{id}/result.csv",
                (self, target) -> Call.to("/console/document-batches/" + target.batchId() + "/result.csv"),
                NOT_FOUND);
        console.addFilter(
                "DELETE /console/document-batches/senders/{userId}",
                (self, target) -> Call.to(
                        "/console/document-batches/senders/" + target.user().userId()),
                new Expect(204, null),
                "It forgets the user on the caller's own batches; the footprint shows B's stay");

        console.add(
                "POST /console/document-exports",
                (self, target) -> Call.to("/console/document-exports")
                        .body(Map.of(
                                "environment", "TEST",
                                "from", LocalDate.now(DianTime.ZONE).toString(),
                                "to", LocalDate.now(DianTime.ZONE).toString(),
                                "issuerId", target.issuerId().toString())),
                NOT_FOUND);
        console.add(
                "GET /console/document-exports/{id}/files/{file}",
                (self, target) -> Call.to("/console/document-exports/" + target.exportId() + "/files/csv"),
                NOT_FOUND);
        console.addFilter(
                "DELETE /console/document-exports/requesters/{userId}",
                (self, target) -> Call.to(
                        "/console/document-exports/requesters/" + target.user().userId()),
                new Expect(204, null),
                "It forgets the user on the caller's own exports; the footprint shows B's stay");

        console.add(
                "GET /console/metrics",
                (self, target) -> Call.to("/console/metrics")
                        .query("issuerId", target.issuerId())
                        .query("from", LocalDate.now().minusDays(7).toString())
                        .query("to", LocalDate.now().plusDays(1).toString()),
                new Expect(200, null, Map.of("totals.total", 0)));
        console.addFilter(
                "GET /console/alerts",
                (self, target) -> Call.to("/console/alerts").query("issuerId", target.issuerId()),
                new Expect(200, null),
                "It narrows the caller's alerts; the answer must show nothing of B");

        console.add(
                "GET /console/api-keys/{id}",
                (self, target) -> Call.to("/console/api-keys/" + target.apiKeyId()),
                NOT_FOUND);
        console.add(
                "GET /console/audit-log/{id}",
                (self, target) -> Call.to("/console/audit-log/" + target.auditEntryId()),
                NOT_FOUND);
        console.add(
                "GET /console/customers/{id}",
                (self, target) -> Call.to("/console/customers/" + target.customerId()),
                NOT_FOUND);
        console.add(
                "PUT /console/customers/{id}",
                (self, target) ->
                        Call.to("/console/customers/" + target.customerId()).body(customer("Cliente Cambiado SAS")),
                NOT_FOUND);
        console.add(
                "GET /console/products/{id}",
                (self, target) -> Call.to("/console/products/" + target.productId()),
                NOT_FOUND);
        console.add(
                "PUT /console/products/{id}",
                (self, target) ->
                        Call.to("/console/products/" + target.productId()).body(product("CAMBIO-2")),
                NOT_FOUND);

        console.add(
                "GET /console/webhook-endpoints/{id}",
                (self, target) -> Call.to("/console/webhook-endpoints/" + target.endpointId()),
                NOT_FOUND);
        console.add(
                "GET /console/webhook-endpoints/{id}/deliveries",
                (self, target) -> Call.to("/console/webhook-endpoints/" + target.endpointId() + "/deliveries"),
                NOT_FOUND);
        console.add(
                "POST /console/webhook-endpoints/{id}/deliveries/{deliveryId}/retry",
                (self, target) -> Call.to("/console/webhook-endpoints/" + target.endpointId() + "/deliveries/"
                        + target.webhookDeliveryId() + "/retry"),
                NOT_FOUND);
        console.add(
                "POST /console/webhook-endpoints/{id}/deliveries/{deliveryId}/retry",
                "own endpoint",
                (self, target) -> Call.to("/console/webhook-endpoints/" + self.endpointId() + "/deliveries/"
                        + target.webhookDeliveryId() + "/retry"),
                NOT_FOUND);

        console.add(
                "POST /console/orders",
                (self, target) -> Call.to("/console/orders").body(Map.of("planVersionId", target.packageVersionId())),
                new Expect(422, "plan_version_not_offered"));
        console.add(
                "PUT /console/subscription/plan-next",
                (self, target) -> Call.to("/console/subscription/plan-next")
                        .body(Map.of("planVersionId", target.subscriptionVersionId())),
                new Expect(422, "plan_version_not_offered"));
        console.add(
                "GET /console/orders/{id}",
                (self, target) -> Call.to("/console/orders/" + target.orderId()),
                NOT_FOUND);
        console.add(
                "GET /console/orders/{id}/invoice/files/{file}",
                (self, target) -> Call.to("/console/orders/" + target.orderId() + "/invoice/files/pdf"),
                NOT_FOUND);
        console.add(
                "GET /console/orders/{id}/credit-notes/{documentId}/files/{file}",
                (self, target) -> Call.to("/console/orders/" + target.orderId() + "/credit-notes/"
                        + target.creditNoteId() + "/files/xml"),
                NOT_FOUND);
        console.add(
                "GET /console/orders/{id}/credit-notes/{documentId}/files/{file}",
                "own order",
                (self, target) -> Call.to(
                        "/console/orders/" + self.orderId() + "/credit-notes/" + target.creditNoteId() + "/files/xml"),
                NOT_FOUND);
        console.add(
                "POST /console/orders/{id}/charge",
                (self, target) -> Call.to("/console/orders/" + target.orderId() + "/charge"),
                NOT_FOUND);

        console.add(
                "POST /console/support-tickets",
                (self, target) -> Call.to("/console/support-tickets")
                        .body(Map.of("message", "Ayuda", "priority", "LOW", "issuerId", target.issuerId())),
                NOT_FOUND);

        // Destructive operations last: the call that reaches the caller's own resources removes them.
        api.add(
                "DELETE /v1/customers/{id}",
                (self, target) -> Call.to("/v1/customers/" + target.customerIdSpare()),
                NOT_FOUND);
        api.add(
                "DELETE /v1/products/{id}",
                (self, target) -> Call.to("/v1/products/" + target.productIdSpare()),
                NOT_FOUND);
        console.add(
                "DELETE /console/customers/{id}",
                (self, target) -> Call.to("/console/customers/" + target.customerId()),
                NOT_FOUND);
        console.add(
                "DELETE /console/products/{id}",
                (self, target) -> Call.to("/console/products/" + target.productId()),
                NOT_FOUND);
        console.add(
                "DELETE /console/api-keys/{id}",
                (self, target) -> Call.to("/console/api-keys/" + target.apiKeyId()),
                NOT_FOUND);
        console.add(
                "DELETE /console/webhook-endpoints/{id}",
                (self, target) -> Call.to("/console/webhook-endpoints/" + target.endpointId()),
                NOT_FOUND);
        console.add(
                "POST /console/webhook-endpoints/{id}/enable",
                (self, target) -> Call.to("/console/webhook-endpoints/" + target.endpointId() + "/enable")
                        .body(Map.of("redeliver", true)),
                NOT_FOUND);
        return List.copyOf(entries);
    }

    private record Builder(List<Entry> entries, Caller caller) {

        void add(String operation, BiFunction<Tenant, Tenant, Call> call, Expect expect) {
            add(operation, "", call, expect);
        }

        void add(String operation, String variant, BiFunction<Tenant, Tenant, Call> call, Expect expect) {
            entries.add(new Entry(operation, variant, caller, call, expect, ""));
        }

        void addFilter(String operation, BiFunction<Tenant, Tenant, Call> call, Expect expect, String reason) {
            entries.add(new Entry(operation, "", caller, call, expect, reason));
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
