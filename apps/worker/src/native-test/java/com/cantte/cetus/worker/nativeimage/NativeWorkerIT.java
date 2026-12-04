package com.cantte.cetus.worker.nativeimage;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;

import com.cantte.cetus.aws.LocalStackSecrets;
import com.cantte.cetus.webhooks.WebhookSignature;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusIntegrationTest;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.openpdf.text.pdf.PdfReader;
import org.openpdf.text.pdf.parser.PdfTextExtractor;

/**
 * The native worker against the real stack: what can break only in the binary (reflection, resources, locales,
 * AWT, XML signatures, KMS and S3 clients, OkHttp, the Resend SDK) is on the path of an invoice from its job to its webhook.
 */
@QuarkusIntegrationTest
@QuarkusTestResource(NativeStack.class)
class NativeWorkerIT {

    private static final Duration PATIENCE = Duration.ofSeconds(60);

    private static LocalStackSecrets secrets;
    private static Fixtures fixtures;

    @BeforeAll
    static void connect() {
        secrets = new LocalStackSecrets(NativeStack.localStackUrl());
        fixtures = new Fixtures(secrets);
    }

    @AfterAll
    static void disconnect() {
        if (secrets != null) {
            secrets.close();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"/q/health/live", "/q/health/ready"})
    void reportsHealthy(String path) {
        given().get(path).then().statusCode(200).body("status", equalTo("UP"));
    }

    @Test
    void sendsATestInvoiceToTheDianAndTellsTheIntegrator() throws Exception {
        Fixtures.Issuer issuer = fixtures.testIssuer();
        String secret = WebhookSignature.newSecret();
        fixtures.webhookEndpoint(issuer, NativeStack.webhooks.url(), secret, "invoice.accepted");

        UUID documentId = fixtures.invoice(issuer);

        awaitAccepted(documentId);
        assertThat(column(documentId, "dian_status_code")).isEqualTo("00");
        assertThat(column(documentId, "cufe")).hasSize(96);
        WebhookReceiver.Delivery delivery = NativeStack.webhooks.next(documentId.toString(), PATIENCE);
        assertThat(delivery.body()).contains("invoice.accepted");
        assertThat(WebhookSignature.verify(
                        secret,
                        delivery.id(),
                        delivery.timestamp(),
                        delivery.signature(),
                        delivery.body(),
                        Instant.now()))
                .isTrue();
        assertThat(pdfText(documentId)).contains("119.000,00").contains("Cliente nativo");
        ResendReceiver.Email email = NativeStack.resend.next(issuer.prefix() + "1", PATIENCE);
        assertThat(email.authorization()).isEqualTo("Bearer " + ResendReceiver.API_KEY);
        assertThat(email.body().get("to").get(0).asText()).isEqualTo(ResendReceiver.TEST_RECIPIENT);
        assertThat(zipEntries(
                        email.body().get("attachments").get(0).get("content").asText()))
                .hasSize(2)
                .contains(issuer.prefix() + "1.pdf")
                .anyMatch(name -> name.startsWith("ad") && name.endsWith(".xml"));
    }

    @Test
    void signsASandboxInvoiceWithTheSeededCertificate() throws Exception {
        UUID documentId = fixtures.invoice(fixtures.sandboxIssuer());

        awaitAccepted(documentId);
        String signed = new String(secrets.getObject(artifact(documentId, "SIGNED_XML", PATIENCE)));
        assertThat(signed).contains("ds:SignatureValue").contains("SignedProperties");
    }

    /** Fails with what the DIAN and the job said: a binary-only failure shows up there, not in the status. */
    private static void awaitAccepted(UUID documentId) throws SQLException, InterruptedException {
        String status = awaitVerdict(documentId);
        if (!"ACCEPTED".equals(status)) {
            throw new AssertionError("Document " + documentId + " ended " + status
                    + "; DIAN " + column(documentId, "dian_status_code") + " " + column(documentId, "dian_errors")
                    + "; job error: "
                    + query(
                                    "select last_error from billing.jobs where reference_id = ? and job_type = 'PROCESS_DOCUMENT' order by created_at desc limit 1",
                                    documentId)
                            .orElse("none"));
        }
    }

    private static String awaitVerdict(UUID documentId) throws SQLException, InterruptedException {
        long deadline = System.nanoTime() + PATIENCE.toNanos();
        String status = column(documentId, "status");
        while (!"ACCEPTED".equals(status) && !"REJECTED".equals(status) && !"FAILED".equals(status)) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError("Document " + documentId + " still " + status + " after " + PATIENCE);
            }
            Thread.sleep(250);
            status = column(documentId, "status");
        }
        return status;
    }

    private static List<String> zipEntries(String base64) throws IOException {
        List<String> names = new ArrayList<>();
        try (ZipInputStream zip =
                new ZipInputStream(new ByteArrayInputStream(Base64.getDecoder().decode(base64)))) {
            for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                names.add(entry.getName());
            }
        }
        return names;
    }

    private static String pdfText(UUID documentId) throws SQLException, InterruptedException, IOException {
        byte[] pdf = secrets.getObject(artifact(documentId, "PDF", PATIENCE));
        try (PdfReader reader = new PdfReader(pdf)) {
            return new PdfTextExtractor(reader).getTextFromPage(1);
        }
    }

    private static String artifact(UUID documentId, String kind, Duration timeout)
            throws SQLException, InterruptedException {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (true) {
            Optional<String> key = query(
                    "select s3_key from billing.document_artifacts where document_id = ? and kind = ?",
                    documentId,
                    kind);
            if (key.isPresent()) {
                return key.get();
            }
            if (System.nanoTime() > deadline) {
                throw new AssertionError("Document " + documentId + " has no " + kind + " after " + timeout);
            }
            Thread.sleep(250);
        }
    }

    private static String column(UUID documentId, String name) throws SQLException {
        return query("select " + name + " from billing.documents where id = ?", documentId)
                .orElse(null);
    }

    private static Optional<String> query(String sql, Object... values) throws SQLException {
        try (Connection db = Fixtures.connect();
                PreparedStatement statement = db.prepareStatement(sql)) {
            for (int i = 0; i < values.length; i++) {
                statement.setObject(i + 1, values[i]);
            }
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next() ? Optional.ofNullable(rows.getString(1)) : Optional.empty();
            }
        }
    }
}
