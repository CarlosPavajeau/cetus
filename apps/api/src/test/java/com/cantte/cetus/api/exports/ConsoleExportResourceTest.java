package com.cantte.cetus.api.exports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.nullValue;

import com.cantte.cetus.api.support.ConsoleUser;
import com.cantte.cetus.api.support.IssuedDocuments;
import com.cantte.cetus.domain.dian.DianTime;
import com.cantte.cetus.jobs.JobTypes;
import com.cantte.cetus.persistence.entity.DocumentExportEntity;
import com.cantte.cetus.persistence.entity.JobEntity;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.Response;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

@QuarkusTest
class ConsoleExportResourceTest {

    // The date documents are issued on (Bogotá), whatever the JVM zone.
    private static final LocalDate TODAY = LocalDate.now(DianTime.ZONE);

    @Test
    void anExportIsQueuedForTheWorkerWithItsCriteriaAndRequester() {
        ConsoleUser user = ConsoleUser.newOrganization();
        IssuedDocuments.Issuer issuer = IssuedDocuments.issuer(user, "Exporta SAS");
        IssuedDocuments.invoice(issuer);

        String id = request(user, body(TODAY.minusDays(30), TODAY, Map.of("issuerId", issuer.id(), "type", "INVOICE")))
                .then()
                .statusCode(202)
                .body("status", equalTo("PENDING"))
                .body("issuerName", equalTo("Acme SAS"))
                .body("type", equalTo("INVOICE"))
                .body("includeFiles", equalTo(false))
                .body("documents", nullValue())
                .extract()
                .path("id");

        UUID exportId = UUID.fromString(id);
        DocumentExportEntity export =
                QuarkusTransaction.requiringNew().call(() -> DocumentExportEntity.findById(exportId));
        assertThat(export.createdBy).isEqualTo(user.userId());
        assertThat(export.createdByEmail).isEqualTo(user.email());
        assertThat(export.issuedFrom).isEqualTo(TODAY.minusDays(30));
        assertThat(export.issuedTo).isEqualTo(TODAY);
        long jobs = QuarkusTransaction.requiringNew()
                .call(() ->
                        JobEntity.count("jobType = ?1 and referenceId = ?2", JobTypes.BUILD_DOCUMENT_EXPORT, exportId));
        assertThat(jobs).isEqualTo(1);
        user.request()
                .queryParam("environment", "TEST")
                .get("/console/document-exports")
                .then()
                .statusCode(200)
                .body("items.id", org.hamcrest.Matchers.contains(id));
    }

    @Test
    void exportsWithoutAnIssuerAreListed() {
        ConsoleUser user = ConsoleUser.newOrganization();
        IssuedDocuments.invoice(IssuedDocuments.issuer(user, "Sin Emisor SAS"));
        String id = request(user, body(TODAY, TODAY, Map.of()))
                .then()
                .statusCode(202)
                .body("issuerName", nullValue())
                .extract()
                .path("id");

        user.request()
                .queryParam("environment", "TEST")
                .get("/console/document-exports")
                .then()
                .statusCode(200)
                .body("items.id", org.hamcrest.Matchers.contains(id))
                .body("items[0].issuerName", nullValue());
    }

    @Test
    void anAccountHasOneExportInProgressAtATime() {
        ConsoleUser user = ConsoleUser.newOrganization();
        IssuedDocuments.invoice(IssuedDocuments.issuer(user, "Una A La Vez SAS"));
        request(user, body(TODAY, TODAY, Map.of())).then().statusCode(202);

        request(user, body(TODAY, TODAY, Map.of())).then().statusCode(409).body("code", equalTo("export_in_progress"));
    }

    @Test
    void thePeriodStartsBeforeItEndsAndSpansAYearAtMost() {
        ConsoleUser user = ConsoleUser.newOrganization();
        IssuedDocuments.invoice(IssuedDocuments.issuer(user, "Periodo SAS"));

        request(user, body(TODAY, TODAY.minusDays(1), Map.of()))
                .then()
                .statusCode(422)
                .body("code", equalTo("invalid_period"));
        request(user, body(TODAY.minusYears(1), TODAY, Map.of()))
                .then()
                .statusCode(422)
                .body("code", equalTo("period_too_long"));
        request(user, body(TODAY.minusYears(1).plusDays(1), TODAY, Map.of()))
                .then()
                .statusCode(202);
    }

    @Test
    void anExportWithoutDocumentsOrWithTooManyIsRefused() {
        ConsoleUser user = ConsoleUser.newOrganization();
        IssuedDocuments.Issuer issuer = IssuedDocuments.issuer(user, "Limites SAS");
        request(user, body(TODAY, TODAY, Map.of())).then().statusCode(422).body("code", equalTo("nothing_to_export"));

        for (int i = 0; i < 4; i++) {
            IssuedDocuments.invoice(issuer);
        }
        // The test limit with files is 3 (application.properties); without them the same documents fit.
        request(user, body(TODAY, TODAY, Map.of("includeFiles", true)))
                .then()
                .statusCode(422)
                .body("code", equalTo("export_too_large"))
                .body("detail", containsString("4 documents match"));
        request(user, body(TODAY, TODAY, Map.of())).then().statusCode(202);
    }

    @Test
    void anIssuerOfAnotherEnvironmentIsNotFound() {
        ConsoleUser user = ConsoleUser.newOrganization();
        IssuedDocuments.Issuer issuer = IssuedDocuments.issuer(user, "Otro Ambiente SAS");
        IssuedDocuments.invoice(issuer);

        request(user, body(TODAY, TODAY, Map.of("issuerId", issuer.id(), "environment", "LIVE")))
                .then()
                .statusCode(404);
    }

    @Test
    void onlyTheFilesOfAReadyUnexpiredExportCanBeDownloaded() {
        ConsoleUser user = ConsoleUser.newOrganization();
        IssuedDocuments.invoice(IssuedDocuments.issuer(user, "Descargas SAS"));
        UUID id = UUID.fromString(request(user, body(TODAY, TODAY, Map.of("includeFiles", true)))
                .then()
                .statusCode(202)
                .extract()
                .<String>path("id"));

        file(user, id, "csv").then().statusCode(404).body("code", equalTo("file_not_available"));

        QuarkusTransaction.requiringNew()
                .run(() -> DocumentExportEntity.lock(id)
                        .orElseThrow()
                        .ready(
                                1,
                                "exports/" + id + "/documentos-a.csv",
                                "exports/" + id + "/documentos-a.zip",
                                Duration.ofDays(7)));
        file(user, id, "csv").then().statusCode(200).body("url", containsString("documentos-a.csv"));
        file(user, id, "zip").then().statusCode(200).body("url", containsString("documentos-a.zip"));
        file(user, id, "pdf").then().statusCode(404);

        // A link asked for a minute before the export expires lives that minute, not the usual five.
        OffsetDateTime deadline = OffsetDateTime.now().plusMinutes(1);
        QuarkusTransaction.requiringNew()
                .run(() -> DocumentExportEntity.<DocumentExportEntity>findById(id).expiresAt = deadline);
        String linkExpires =
                file(user, id, "csv").then().statusCode(200).extract().path("expiresAt");
        assertThat(OffsetDateTime.parse(linkExpires)).isBeforeOrEqualTo(deadline.plusSeconds(1));

        QuarkusTransaction.requiringNew()
                .run(() -> DocumentExportEntity.<DocumentExportEntity>findById(id).expiresAt =
                        OffsetDateTime.now().minusMinutes(1));
        file(user, id, "csv").then().statusCode(404).body("code", equalTo("file_not_available"));
    }

    @Test
    void aRequesterWhoLeftIsNoLongerEmailed() {
        ConsoleUser user = ConsoleUser.newOrganization();
        IssuedDocuments.invoice(IssuedDocuments.issuer(user, "Se Fue SAS"));
        UUID id = UUID.fromString(request(user, body(TODAY, TODAY, Map.of()))
                .then()
                .statusCode(202)
                .extract()
                .<String>path("id"));

        user.request()
                .delete("/console/document-exports/requesters/" + user.userId())
                .then()
                .statusCode(204);

        DocumentExportEntity export = QuarkusTransaction.requiringNew().call(() -> DocumentExportEntity.findById(id));
        assertThat(export.createdByEmail).isNull();
    }

    private static Map<String, Object> body(LocalDate from, LocalDate to, Map<String, Object> extra) {
        Map<String, Object> body = new HashMap<>();
        body.put("environment", "TEST");
        body.put("from", from.toString());
        body.put("to", to.toString());
        body.putAll(extra);
        return body;
    }

    private static Response request(ConsoleUser user, Map<String, Object> body) {
        return user.request().body(body).post("/console/document-exports");
    }

    private static Response file(ConsoleUser user, UUID id, String file) {
        return user.request().get("/console/document-exports/" + id + "/files/" + file);
    }
}
