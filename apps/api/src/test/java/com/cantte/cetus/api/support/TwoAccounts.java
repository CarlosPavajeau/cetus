package com.cantte.cetus.api.support;

import static com.cantte.cetus.api.support.IssuedDocuments.api;

import com.cantte.cetus.api.admin.PlatformRoles;
import com.cantte.cetus.domain.dian.DianTime;
import com.cantte.cetus.persistence.audit.Actor;
import com.cantte.cetus.persistence.entity.BillingOrderEntity;
import com.cantte.cetus.persistence.entity.DocumentArtifactEntity;
import com.cantte.cetus.persistence.entity.DocumentEntity;
import com.cantte.cetus.persistence.entity.DocumentExportEntity;
import com.cantte.cetus.persistence.entity.IssuerEntity;
import com.cantte.cetus.persistence.entity.PaymentReversalEntity;
import com.cantte.cetus.persistence.entity.WebhookDeliveryEntity;
import com.cantte.cetus.webhooks.WebhookEventType;
import com.cantte.cetus.webhooks.WebhookPublisher;
import io.quarkus.arc.Arc;
import io.quarkus.hibernate.orm.panache.Panache;
import io.quarkus.narayana.jta.QuarkusTransaction;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Two accounts with one of every resource a client reaches by ID, built the same way, so a test can call as one of
 * them with the other's IDs.
 */
public record TwoAccounts(Tenant a, Tenant b) {

    private static final ConsoleUser ADMIN = ConsoleUser.platformStaff(PlatformRoles.ADMIN);

    /**
     * An account and its resources. {@code apiKey} is the TEST key its calls use; {@code apiKeyId} is a second key,
     * there to be read and revoked.
     */
    public record Tenant(
            ConsoleUser user,
            String apiKey,
            UUID accountId,
            String accountName,
            String issuerName,
            UUID issuerId,
            UUID rangeId,
            UUID invoiceId,
            UUID creditNoteId,
            UUID debitNoteId,
            UUID posTicketId,
            UUID posAdjustmentNoteId,
            UUID batchId,
            UUID exportId,
            UUID endpointId,
            UUID webhookDeliveryId,
            UUID apiKeyId,
            UUID customerId,
            UUID customerIdSpare,
            String customerName,
            UUID productId,
            UUID productIdSpare,
            UUID orderId,
            UUID packageVersionId,
            UUID subscriptionVersionId,
            UUID ticketId,
            String contactEmailPending,
            long auditEntryId) {

        /** What the other account must never see of this one: its IDs and the names it chose. */
        public List<String> marks() {
            return List.of(
                    accountId.toString(),
                    accountName,
                    issuerName,
                    issuerId.toString(),
                    rangeId.toString(),
                    invoiceId.toString(),
                    creditNoteId.toString(),
                    debitNoteId.toString(),
                    posTicketId.toString(),
                    posAdjustmentNoteId.toString(),
                    batchId.toString(),
                    exportId.toString(),
                    endpointId.toString(),
                    webhookDeliveryId.toString(),
                    apiKeyId.toString(),
                    customerId.toString(),
                    customerIdSpare.toString(),
                    customerName,
                    productId.toString(),
                    productIdSpare.toString(),
                    orderId.toString(),
                    packageVersionId.toString(),
                    subscriptionVersionId.toString(),
                    ticketId.toString(),
                    contactEmailPending,
                    user.userId(),
                    user.email());
        }
    }

    public static TwoAccounts create() {
        return new TwoAccounts(tenant("900100201"), tenant("900100202"));
    }

    private static Tenant tenant(String nit) {
        String tag = UUID.randomUUID().toString().substring(0, 8);
        ConsoleUser user = ConsoleUser.newOrganization();
        String accountName = "Cuenta " + tag + " SAS";
        UUID accountId = UUID.fromString(ConsoleFixtures.bootstrap(user, accountName));
        UUID issuerId = UUID.fromString(ConsoleFixtures.habilitated(user, nit).issuerId());
        String issuerName = "Emisor " + tag + " SAS";
        QuarkusTransaction.requiringNew()
                .run(() -> IssuerEntity.update("legalName = ?1 where id = ?2", issuerName, issuerId));
        UUID rangeId = UUID.fromString(ConsoleFixtures.addRange(user, issuerId.toString(), "SETT"));
        ConsoleFixtures.addCreditNoteRange(user, issuerId.toString());
        ConsoleFixtures.addDebitNoteRange(user, issuerId.toString());

        String apiKey = user.request()
                .body(Map.of("name", "ERP", "environment", "TEST"))
                .post("/console/api-keys")
                .then()
                .statusCode(200)
                .extract()
                .path("secret");
        UUID apiKeyId = UUID.fromString(user.request()
                .body(Map.of("name", "Respaldo", "environment", "TEST"))
                .post("/console/api-keys")
                .then()
                .statusCode(200)
                .extract()
                .path("key.id"));

        UUID invoiceId = IssuedDocuments.invoice(new IssuedDocuments.Issuer(issuerId.toString(), apiKey));
        accept(invoiceId, "fv.xml");
        UUID creditNoteId = note(apiKey, "/v1/credit-notes", invoiceId, "PARTIAL_RETURN");
        accept(creditNoteId, "nc.xml");
        UUID debitNoteId = note(apiKey, "/v1/debit-notes", invoiceId, "INTEREST");
        accept(debitNoteId, "nd.xml");
        UUID posTicketId = posTicket(user, issuerId, apiKey);
        accept(posTicketId, "ds.xml");
        UUID posAdjustmentNoteId = posAdjustmentNote(user, issuerId, apiKey, posTicketId);
        accept(posAdjustmentNoteId, "ncs.xml");

        UUID batchId = UUID.fromString(user.request()
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .body(Map.of("issuerId", issuerId.toString(), "items", List.of(batchItem())))
                .post("/console/document-batches")
                .then()
                .statusCode(202)
                .extract()
                .path("id"));
        // As the worker does once it expands the batch.
        QuarkusTransaction.requiringNew()
                .run(() -> DocumentEntity.update("batchId = ?1, batchPosition = 0 where id = ?2", batchId, invoiceId));

        UUID exportId = UUID.fromString(user.request()
                .body(Map.of(
                        "environment", "TEST",
                        "from", LocalDate.now(DianTime.ZONE).toString(),
                        "to", LocalDate.now(DianTime.ZONE).toString(),
                        "issuerId", issuerId.toString()))
                .post("/console/document-exports")
                .then()
                .statusCode(202)
                .extract()
                .path("id"));
        // As the worker leaves it, so another export can be asked for and its files downloaded.
        QuarkusTransaction.requiringNew()
                .run(() -> DocumentExportEntity.lock(exportId)
                        .orElseThrow()
                        .ready(4, "exports/" + exportId + "/documentos.csv", null, Duration.ofDays(7)));

        UUID endpointId = UUID.fromString(user.request()
                .body(Map.of("url", "https://hooks.example.com/" + tag, "environment", "TEST"))
                .post("/console/webhook-endpoints")
                .then()
                .statusCode(200)
                .extract()
                .path("endpoint.id"));
        UUID webhookDeliveryId = QuarkusTransaction.requiringNew().call(() -> {
            Arc.container()
                    .instance(WebhookPublisher.class)
                    .get()
                    .publish(WebhookEventType.INVOICE_ACCEPTED, DocumentEntity.findById(invoiceId));
            return WebhookDeliveryEntity.<WebhookDeliveryEntity>find("endpointId", endpointId)
                    .firstResult()
                    .id;
        });

        String customerName = "Cliente " + tag + " SAS";
        UUID customerId = customer(user, customerName, "900888777");
        UUID customerIdSpare = customer(user, customerName, "900888778");
        UUID productId = product(user, "SRV-" + tag);
        UUID productIdSpare = product(user, "SRV2-" + tag);

        user.request()
                .body(Map.of(
                        "personType", "LEGAL_ENTITY",
                        "identificationType", "NIT",
                        "identificationNumber", nit,
                        "legalName", accountName,
                        "taxLevelCodes", List.of("O-13"),
                        "taxScheme", "IVA",
                        "email", "facturas@cuenta.test"))
                .put("/console/billing-profile")
                .then()
                .statusCode(200);
        UUID orderId = UUID.fromString(user.request()
                .body(Map.of("planVersionId", versionOf(user, "EMPRENDEDOR")))
                .post("/console/orders")
                .then()
                .statusCode(201)
                .extract()
                .path("id"));
        QuarkusTransaction.requiringNew().run(() -> {
            PaymentReversalEntity reversal = PaymentReversalEntity.request(
                    BillingOrderEntity.findById(orderId),
                    PaymentReversalEntity.Kind.REFUND,
                    PaymentReversalEntity.Mode.EXTERNAL,
                    1000,
                    null,
                    Actor.system(),
                    "Devolución");
            reversal.status = PaymentReversalEntity.Status.APPROVED;
            reversal.approvedAt = OffsetDateTime.now();
            reversal.creditNoteDocumentId = creditNoteId;
        });
        UUID packageVersionId = privatePlan(accountId, "PACKAGE");
        UUID subscriptionVersionId = privatePlan(accountId, "SUBSCRIPTION");
        Arc.container().instance(Subscriptions.class).get().subscribe(accountId, "INICIAL", 100);

        UUID ticketId = UUID.fromString(user.request()
                .body(Map.of("message", "No llega la factura", "priority", "LOW", "issuerId", issuerId.toString()))
                .post("/console/support-tickets")
                .then()
                .statusCode(201)
                .extract()
                .path("id"));
        String contactEmailPending = "tecnico-" + tag + "@cuenta.test";
        user.request()
                .body(Map.of("email", contactEmailPending))
                .put("/console/contacts/TECHNICAL")
                .then()
                .statusCode(200);

        long auditEntryId = user.request()
                .get("/console/audit-log")
                .then()
                .statusCode(200)
                .extract()
                .jsonPath()
                .getLong("items[0].id");

        return new Tenant(
                user,
                apiKey,
                accountId,
                accountName,
                issuerName,
                issuerId,
                rangeId,
                invoiceId,
                creditNoteId,
                debitNoteId,
                posTicketId,
                posAdjustmentNoteId,
                batchId,
                exportId,
                endpointId,
                webhookDeliveryId,
                apiKeyId,
                customerId,
                customerIdSpare,
                customerName,
                productId,
                productIdSpare,
                orderId,
                packageVersionId,
                subscriptionVersionId,
                ticketId,
                contactEmailPending,
                auditEntryId);
    }

    private static void accept(UUID documentId, String fileName) {
        IssuedDocuments.accept(documentId);
        IssuedDocuments.artifact(documentId, DocumentArtifactEntity.Kind.SIGNED_XML, fileName);
    }

    /** A ticket of the issuer, once it has a POS software (as the onboarding will save it) and range. */
    private static UUID posTicket(ConsoleUser user, UUID issuerId, String apiKey) {
        QuarkusTransaction.requiringNew()
                .run(() -> Panache.getEntityManager()
                        .createNativeQuery("""
                                INSERT INTO billing.issuer_software_credentials
                                    (id, issuer_id, software_id, pin_sealed, purpose)
                                SELECT gen_random_uuid(), issuer_id, software_id, pin_sealed, 'POS'
                                FROM billing.issuer_software_credentials WHERE issuer_id = :issuer AND active
                                """)
                        .setParameter("issuer", issuerId)
                        .executeUpdate());
        Map<String, Object> range = ConsoleFixtures.rangeRequest("EPOS");
        range.put("documentType", "POS_TICKET");
        range.remove("technicalKey");
        user.request()
                .body(range)
                .post("/console/issuers/" + issuerId + "/numbering-ranges")
                .then()
                .statusCode(200);
        return UUID.fromString(api(apiKey)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .body(posTicketRequest(issuerId))
                .post("/v1/pos-tickets")
                .then()
                .statusCode(202)
                .extract()
                .path("id"));
    }

    /** A note that takes part of the ticket, from the range of its type, which needs no resolution. */
    private static UUID posAdjustmentNote(ConsoleUser user, UUID issuerId, String apiKey, UUID ticketId) {
        user.request()
                .body(Map.of("documentType", "POS_ADJUSTMENT_NOTE", "prefix", "NAP", "from", 1, "to", 9999))
                .post("/console/issuers/" + issuerId + "/numbering-ranges")
                .then()
                .statusCode(200);
        return UUID.fromString(api(apiKey)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .body(posAdjustmentNoteRequest(ticketId))
                .post("/v1/pos-adjustment-notes")
                .then()
                .statusCode(202)
                .extract()
                .path("id"));
    }

    public static Map<String, Object> posAdjustmentNoteRequest(UUID ticketId) {
        return Map.of(
                "posTicketId",
                ticketId.toString(),
                "concept",
                "REBATE",
                "description",
                "Rebaja",
                "lines",
                List.of(Map.of("itemCode", "SKU-1", "description", "Café", "quantity", 1, "unitPrice", 100)));
    }

    public static Map<String, Object> posTicketRequest(UUID issuerId) {
        return Map.of(
                "issuerId",
                issuerId.toString(),
                "register",
                Map.of("plate", "CAJA-1", "location", "Centro", "cashier", "Ana", "saleCode", "V-1"),
                "payment",
                Map.of("method", "CASH", "meansCode", "10"),
                "lines",
                List.of(Map.of("itemCode", "SKU-1", "description", "Café", "quantity", 1, "unitPrice", 1000)));
    }

    private static UUID note(String apiKey, String path, UUID invoiceId, String concept) {
        Map<String, Object> line = Map.of(
                "itemCode", "SERV-1", "description", "Servicio", "quantity", 1, "unitPrice", 1000, "taxes", List.of());
        return UUID.fromString(api(apiKey)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .body(Map.of(
                        "invoiceId",
                        invoiceId.toString(),
                        "concept",
                        concept,
                        "description",
                        "Ajuste",
                        "lines",
                        List.of(line)))
                .post(path)
                .then()
                .statusCode(202)
                .extract()
                .path("id"));
    }

    private static Map<String, Object> batchItem() {
        Map<String, Object> customer = new HashMap<>(Map.of(
                "personType", "LEGAL_ENTITY",
                "identificationType", "NIT",
                "identificationNumber", "900999999",
                "legalName", "Cliente Lote SAS",
                "taxScheme", "IVA"));
        return Map.of(
                "reference",
                "L-1",
                "customer",
                customer,
                "payment",
                Map.of("method", "CASH", "meansCode", "10"),
                "lines",
                List.of(Map.of("description", "Servicio", "quantity", 1, "unitPrice", 1000)));
    }

    private static String versionOf(ConsoleUser user, String code) {
        return user.request()
                .get("/console/plans")
                .then()
                .statusCode(200)
                .extract()
                .jsonPath()
                .getString("find { it.code == '%s' }.version.id".formatted(code));
    }

    private static UUID customer(ConsoleUser user, String legalName, String nit) {
        return UUID.fromString(user.request()
                .body(Map.of(
                        "personType", "LEGAL_ENTITY",
                        "identificationType", "NIT",
                        "identificationNumber", nit,
                        "legalName", legalName,
                        "taxScheme", "IVA"))
                .post("/console/customers?environment=TEST")
                .then()
                .statusCode(201)
                .extract()
                .path("id"));
    }

    private static UUID product(ConsoleUser user, String code) {
        return UUID.fromString(user.request()
                .body(Map.of("code", code, "description", "Servicio", "unitPrice", 100000))
                .post("/console/products?environment=TEST")
                .then()
                .statusCode(201)
                .extract()
                .path("id"));
    }

    /** An unlisted plan of the kind (PACKAGE or SUBSCRIPTION) with a version only the account can buy. */
    private static UUID privatePlan(UUID accountId, String kind) {
        String code = "PRIV_"
                + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
        Map<String, Object> plan =
                new HashMap<>(Map.of("code", code, "name", "Plan privado", "kind", kind, "listed", false));
        Map<String, Object> terms = new HashMap<>(Map.of(
                "priceCents",
                50_000_000,
                "taxIncluded",
                true,
                "taxRate",
                "0",
                "documentsIncluded",
                5000,
                "issuersIncluded",
                3,
                "accountId",
                accountId.toString()));
        if (kind.equals("PACKAGE")) {
            plan.put("validityMonths", 12);
        } else {
            terms.put("priceOverageCents", 4_000);
        }
        String planId = ADMIN.request()
                .body(plan)
                .post("/admin/plans")
                .then()
                .statusCode(200)
                .extract()
                .path("id");
        return UUID.fromString(ADMIN.request()
                .body(terms)
                .post("/admin/plans/" + planId + "/versions")
                .then()
                .statusCode(200)
                .extract()
                .path("id"));
    }
}
