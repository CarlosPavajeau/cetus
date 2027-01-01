package com.cantte.cetus.api.isolation;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

import com.cantte.cetus.api.support.IssuedDocuments;
import com.cantte.cetus.api.support.TwoAccounts;
import com.cantte.cetus.api.support.TwoAccounts.Tenant;
import com.cantte.cetus.domain.model.DocumentStatus;
import com.cantte.cetus.domain.model.DocumentType;
import com.cantte.cetus.domain.model.Environment;
import com.cantte.cetus.persistence.entity.DocumentEntity;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import io.restassured.path.json.JsonPath;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

/** Account A's listings, with and without filters and cursors, never show account B's resources. */
@QuarkusTest
class CrossAccountListingTest {

    private static TwoAccounts accounts;

    /**
     * {@code query} is built from the target account, for filters and cursors that name it; {@code own} is what of
     * A the listing shows, so it cannot pass empty, or null for one that may be empty.
     */
    private record Listing(
            boolean api, String path, Function<Tenant, Map<String, Object>> query, Function<Tenant, String> own) {

        static Listing console(String path, Function<Tenant, String> own) {
            return new Listing(false, path, tenant -> Map.of(), own);
        }

        static Listing console(String path, Function<Tenant, Map<String, Object>> query, Function<Tenant, String> own) {
            return new Listing(false, path, query, own);
        }

        static Listing api(String path, Function<Tenant, String> own) {
            return new Listing(true, path, tenant -> Map.of(), own);
        }

        static Listing api(String path, Function<Tenant, Map<String, Object>> query, Function<Tenant, String> own) {
            return new Listing(true, path, query, own);
        }
    }

    @Test
    void listingsShowOnlyTheCallersResources() {
        Tenant a = accounts().a();
        String from = LocalDate.now().minusDays(7).toString();
        String to = LocalDate.now().plusDays(1).toString();
        List<Listing> listings = List.of(
                Listing.api("/v1/issuers", tenant -> tenant.issuerId().toString()),
                Listing.api("/v1/customers", tenant -> tenant.customerId().toString()),
                Listing.api("/v1/products", tenant -> tenant.productId().toString()),
                Listing.console("/console/account", tenant -> tenant.accountId().toString()),
                Listing.console("/console/billing-profile", Tenant::accountName),
                Listing.console("/console/issuers", tenant -> tenant.issuerId().toString()),
                Listing.console(
                        "/console/issuers/" + a.issuerId() + "/numbering-ranges",
                        tenant -> tenant.rangeId().toString()),
                Listing.console(
                        "/console/documents", tenant -> tenant.invoiceId().toString()),
                Listing.console(
                        "/console/documents",
                        tenant -> Map.of("status", "ACCEPTED", "type", "INVOICE", "from", from, "to", to),
                        tenant -> tenant.invoiceId().toString()),
                Listing.console(
                        "/console/document-batches", tenant -> tenant.batchId().toString()),
                Listing.console(
                        "/console/document-exports", tenant -> tenant.exportId().toString()),
                Listing.console(
                        "/console/document-batches/" + a.batchId() + "/documents",
                        tenant -> tenant.invoiceId().toString()),
                Listing.console(
                        "/console/webhook-endpoints",
                        tenant -> tenant.endpointId().toString()),
                Listing.console(
                        "/console/webhook-endpoints/" + a.endpointId() + "/deliveries",
                        tenant -> tenant.webhookDeliveryId().toString()),
                Listing.console("/console/api-keys", tenant -> tenant.apiKeyId().toString()),
                Listing.console(
                        "/console/customers", tenant -> tenant.customerId().toString()),
                Listing.console(
                        "/console/products", tenant -> tenant.productId().toString()),
                Listing.console("/console/audit-log", tenant -> tenant.user().userId()),
                Listing.console("/console/orders", tenant -> tenant.orderId().toString()),
                Listing.console(
                        "/console/support-tickets", tenant -> tenant.ticketId().toString()),
                Listing.console("/console/contacts", Tenant::contactEmailPending),
                Listing.console(
                        "/console/plans", tenant -> tenant.packageVersionId().toString()),
                Listing.console(
                        "/console/metrics/issuers",
                        tenant -> Map.of("from", from, "to", to),
                        tenant -> tenant.issuerId().toString()),
                Listing.console("/console/metrics", tenant -> Map.of("from", from, "to", to), null),
                Listing.console("/console/alerts", null),
                Listing.console("/console/credits", null),
                Listing.console("/console/usage", null),
                Listing.console("/console/subscription", null));

        assertThat(failures(listings)).isEmpty();
    }

    @Test
    void anotherAccountsCursorShowsNothingOfIt() {
        Tenant b = accounts().b();
        String cursor = b.user()
                .request()
                .queryParam("environment", "TEST")
                .queryParam("limit", 1)
                .get("/console/documents")
                .then()
                .statusCode(200)
                .extract()
                .path("nextCursor");
        assertThat(cursor).isNotNull();
        List<Listing> listings = List.of(
                Listing.console("/console/documents", tenant -> Map.of("before", cursor), null),
                Listing.console("/console/documents", tenant -> Map.of("before", tenant.debitNoteId()), null),
                Listing.console("/console/document-batches", tenant -> Map.of("before", tenant.batchId()), null),
                Listing.console("/console/document-exports", tenant -> Map.of("before", tenant.exportId()), null),
                Listing.console("/console/customers", tenant -> Map.of("before", tenant.customerId()), null),
                Listing.console("/console/products", tenant -> Map.of("before", tenant.productId()), null),
                Listing.console("/console/audit-log", tenant -> Map.of("before", tenant.auditEntryId() + 1), null),
                Listing.console("/console/support-tickets", tenant -> Map.of("before", tenant.ticketId()), null),
                Listing.api("/v1/customers", tenant -> Map.of("before", tenant.customerId()), null),
                Listing.api("/v1/products", tenant -> Map.of("before", tenant.productId()), null));

        assertThat(failures(listings)).isEmpty();
    }

    @Test
    void filteringByAnotherAccountsIssuerOrBatchShowsNothing() {
        List<Listing> listings = List.of(
                Listing.console("/console/documents", tenant -> Map.of("issuerId", tenant.issuerId()), null),
                Listing.console("/console/documents", tenant -> Map.of("batchId", tenant.batchId()), null),
                Listing.console(
                        "/console/metrics/issuers",
                        tenant -> Map.of(
                                "issuerId",
                                tenant.issuerId(),
                                "from",
                                LocalDate.now().minusDays(7).toString(),
                                "to",
                                LocalDate.now().plusDays(1).toString()),
                        null));

        assertThat(failures(listings)).isEmpty();
    }

    @Test
    void metricsCountAndAddUpOnlyTheCallersDocuments() {
        Tenant a = accounts().a();
        Tenant b = accounts().b();
        UUID extra =
                IssuedDocuments.invoice(new IssuedDocuments.Issuer(b.issuerId().toString(), b.apiKey()));
        IssuedDocuments.accept(extra);
        List<DocumentEntity> own = QuarkusTransaction.requiringNew()
                .call(() ->
                        DocumentEntity.list("accountId = ?1 and environment = ?2", a.accountId(), Environment.TEST));
        String from = LocalDate.now().minusDays(7).toString();
        String to = LocalDate.now().plusDays(1).toString();

        JsonPath metrics = a.user()
                .request()
                .queryParam("environment", "TEST")
                .queryParam("from", from)
                .queryParam("to", to)
                .get("/console/metrics")
                .then()
                .statusCode(200)
                .extract()
                .jsonPath();

        assertThat(metrics.getLong("totals.total")).isEqualTo(own.size());
        assertThat(metrics.getList("amounts")).hasSize(1);
        assertThat(new BigDecimal(metrics.getString("amounts[0].invoiced")))
                // A ticket is a sale like an invoice.
                .isEqualByComparingTo(
                        acceptedTotal(own, DocumentType.INVOICE).add(acceptedTotal(own, DocumentType.POS_TICKET)));
        assertThat(new BigDecimal(metrics.getString("amounts[0].credited")))
                .isEqualByComparingTo(acceptedTotal(own, DocumentType.CREDIT_NOTE)
                        .add(acceptedTotal(own, DocumentType.POS_ADJUSTMENT_NOTE)));
        assertThat(new BigDecimal(metrics.getString("amounts[0].debited")))
                .isEqualByComparingTo(acceptedTotal(own, DocumentType.DEBIT_NOTE));
    }

    private static BigDecimal acceptedTotal(List<DocumentEntity> documents, DocumentType type) {
        return documents.stream()
                .filter(doc -> doc.documentType == type && doc.status == DocumentStatus.ACCEPTED)
                .map(doc -> doc.payableAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static List<String> failures(List<Listing> listings) {
        Tenant a = accounts().a();
        Tenant b = accounts().b();
        List<String> failures = new ArrayList<>();
        for (Listing listing : listings) {
            Response response =
                    request(listing, a).queryParams(listing.query().apply(b)).get(listing.path());
            String label = listing.path() + " " + listing.query().apply(b);
            String body = response.asString();
            if (response.statusCode() != 200) {
                failures.add(label + ": answered " + response.statusCode() + " " + body);
                continue;
            }
            b.marks().stream().filter(body::contains).forEach(mark -> failures.add(label + ": shows B's " + mark));
            if (listing.own() != null) {
                String own = listing.own().apply(a);
                String bodyOwn = request(listing, a)
                        .queryParams(listing.query().apply(a))
                        .get(listing.path())
                        .asString();
                if (!bodyOwn.contains(own)) {
                    failures.add(label + ": does not show A's own " + own + ", so it proves nothing: " + bodyOwn);
                }
            }
        }
        return failures;
    }

    private static RequestSpecification request(Listing listing, Tenant caller) {
        return listing.api()
                ? given().header("Authorization", "Bearer " + caller.apiKey()).contentType(ContentType.JSON)
                : caller.user().request().queryParam("environment", "TEST");
    }

    private static TwoAccounts accounts() {
        if (accounts == null) {
            accounts = TwoAccounts.create();
        }
        return accounts;
    }
}
