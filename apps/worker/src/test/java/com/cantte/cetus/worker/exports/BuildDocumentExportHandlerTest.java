package com.cantte.cetus.worker.exports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cantte.cetus.aws.DocumentStorage;
import com.cantte.cetus.domain.Ids;
import com.cantte.cetus.domain.dian.DianTime;
import com.cantte.cetus.domain.model.DocumentStatus;
import com.cantte.cetus.domain.model.DocumentType;
import com.cantte.cetus.domain.model.Environment;
import com.cantte.cetus.jobs.JobQueue;
import com.cantte.cetus.jobs.JobTypes;
import com.cantte.cetus.notifications.NotificationKind;
import com.cantte.cetus.persistence.entity.DocumentArtifactEntity;
import com.cantte.cetus.persistence.entity.DocumentEntity;
import com.cantte.cetus.persistence.entity.DocumentExportEntity;
import com.cantte.cetus.persistence.entity.JobEntity;
import com.cantte.cetus.persistence.entity.NotificationEntity;
import com.cantte.cetus.worker.runner.RetryLater;
import com.cantte.cetus.worker.support.FakeDocumentStorage;
import com.cantte.cetus.worker.support.NotificationRecorder;
import com.cantte.cetus.worker.support.WorkerFixtures;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.Test;

@QuarkusTest
class BuildDocumentExportHandlerTest {

    // The date documents are issued on (Bogotá), whatever the JVM zone.
    private static final LocalDate TODAY = LocalDate.now(DianTime.ZONE);

    @Inject
    BuildDocumentExportHandler handler;

    @Inject
    WorkerFixtures fixtures;

    @Inject
    DocumentStorage storage;

    @Inject
    NotificationRecorder notifications;

    @Inject
    JobQueue jobs;

    @Test
    void theCsvHoldsEveryMatchingDocumentOfTheAccountAcrossPages() throws Exception {
        UUID invoice = fixtures.invoice();
        UUID accountId = document(invoice).accountId;
        UUID note = fixtures.creditNote(invoice);
        UUID second = fixtures.invoiceFor(accountId);
        UUID third = fixtures.invoiceFor(accountId);
        UUID lastMonth = fixtures.invoiceFor(accountId);
        QuarkusTransaction.requiringNew().run(() -> {
            DocumentEntity.<DocumentEntity>findById(lastMonth).issueDate = TODAY.minusMonths(1);
            DocumentEntity rejected = DocumentEntity.findById(third);
            rejected.status = DocumentStatus.REJECTED;
            rejected.dianErrors = List.of("=CUFE inválido", "FAJ43b; nombre");
        });
        UUID otherAccount = fixtures.invoice();
        UUID export = export(accountId, TODAY, TODAY, false, null);

        handler.handle(job(export));

        DocumentExportEntity ready = find(export);
        assertThat(ready.status).isEqualTo(DocumentExportEntity.Status.READY);
        assertThat(ready.documents).isEqualTo(4);
        assertThat(ready.zipKey).isNull();
        assertThat(ready.expiresAt)
                .isBetween(
                        OffsetDateTime.now().plusDays(7).minusMinutes(1),
                        OffsetDateTime.now().plusDays(7).plusMinutes(1));
        assertThat(ready.csvKey)
                .isEqualTo("exports/%s/%s/documentos-%s-a-%s.csv".formatted(accountId, export, TODAY, TODAY));

        String csv = new String(storage.get(ready.csvKey), StandardCharsets.UTF_8);
        assertThat(csv).startsWith("﻿Tipo;Número;CUFE/CUDE;");
        List<String> lines = List.of(csv.substring(1).split("\r\n"));
        assertThat(lines).hasSize(5);
        Map<UUID, String> byDocument = new LinkedHashMap<>();
        for (UUID id : List.of(invoice, note, second, third)) {
            String number = document(id).fullNumber();
            byDocument.put(
                    id,
                    lines.stream()
                            .filter(line -> line.split(";")[1].equals(number))
                            .findFirst()
                            .orElseThrow());
        }
        DocumentEntity invoiceDoc = document(invoice);
        String[] invoiceCells = byDocument.get(invoice).split(";", -1);
        assertThat(invoiceCells[0]).isEqualTo("Factura");
        assertThat(invoiceCells[3]).isEqualTo(TODAY.toString());
        assertThat(invoiceCells[4]).isEqualTo("10:30");
        assertThat(invoiceCells[6]).isEqualTo("900123456");
        assertThat(invoiceCells[7]).isEqualTo("Cetus Pruebas SAS");
        assertThat(invoiceCells[9]).isEqualTo("OPTICAS GMO COLOMBIA S A S");
        assertThat(invoiceCells[16])
                .isEqualTo(invoiceDoc.payableAmount.toPlainString().replace('.', ','));
        assertThat(invoiceCells[14])
                .isEqualTo(invoiceDoc
                        .taxInclusiveAmount
                        .subtract(invoiceDoc.lineExtensionAmount)
                        .toPlainString()
                        .replace('.', ','));
        String[] noteCells = byDocument.get(note).split(";", -1);
        assertThat(noteCells[0]).isEqualTo("Nota crédito");
        assertThat(noteCells[19]).isEqualTo(invoiceDoc.fullNumber());
        // Formula-like and separator-holding text stays text in one cell.
        assertThat(byDocument.get(third)).contains(";Rechazada;\"'=CUFE inválido | FAJ43b; nombre\";");
        assertThat(csv)
                .doesNotContain(document(lastMonth).fullNumber())
                .doesNotContain(document(otherAccount).fullNumber());
    }

    @Test
    void theZipHoldsTheAttachedDocumentAndPdfOfEachDocumentThatHasThem() throws Exception {
        UUID invoice = fixtures.invoice();
        UUID accountId = document(invoice).accountId;
        UUID pending = fixtures.invoiceFor(accountId);
        artifact(invoice, DocumentArtifactEntity.Kind.ATTACHED_DOCUMENT, "ad0900123456.xml", "<AttachedDocument/>");
        artifact(invoice, DocumentArtifactEntity.Kind.PDF, "fv0900123456.pdf", "%PDF-1.7");
        artifact(invoice, DocumentArtifactEntity.Kind.SIGNED_XML, "fv0900123456.xml", "<Invoice/>");
        UUID export = export(accountId, TODAY, TODAY, true, DocumentType.INVOICE);

        handler.handle(job(export));

        DocumentExportEntity ready = find(export);
        assertThat(ready.documents).isEqualTo(2);
        String folder = "900123456/facturas/" + document(invoice).fullNumber();
        assertThat(entries(storage.get(ready.zipKey)))
                .containsExactlyInAnyOrderEntriesOf(Map.of(
                        folder + "/ad0900123456.xml", "<AttachedDocument/>",
                        folder + "/fv0900123456.pdf", "%PDF-1.7"));
        assertThat(new String(storage.get(ready.csvKey), StandardCharsets.UTF_8))
                .contains(document(pending).fullNumber());
    }

    @Test
    void documentsWithTheSameNumberKeepTheirFilesApartInTheZip() throws Exception {
        UUID invoice = fixtures.invoice();
        UUID accountId = document(invoice).accountId;
        UUID note = fixtures.creditNote(invoice);
        // A note range may share the invoices' prefix: both documents then have the same full number.
        QuarkusTransaction.requiringNew().run(() -> {
            DocumentEntity source = DocumentEntity.findById(invoice);
            DocumentEntity copy = DocumentEntity.findById(note);
            copy.prefix = source.prefix;
            copy.number = source.number;
        });
        String number = document(invoice).fullNumber();
        artifact(invoice, DocumentArtifactEntity.Kind.PDF, number + ".pdf", "factura");
        artifact(note, DocumentArtifactEntity.Kind.PDF, number + ".pdf", "nota");
        UUID export = export(accountId, TODAY, TODAY, true, null);

        handler.handle(job(export));

        DocumentExportEntity ready = find(export);
        assertThat(ready.status).isEqualTo(DocumentExportEntity.Status.READY);
        assertThat(entries(storage.get(ready.zipKey)))
                .containsExactlyInAnyOrderEntriesOf(Map.of(
                        "900123456/facturas/" + number + "/" + number + ".pdf", "factura",
                        "900123456/notas-credito/" + number + "/" + number + ".pdf", "nota"));
    }

    @Test
    void documentsCreatedAfterTheRequestAreLeftOut() throws Exception {
        UUID invoice = fixtures.invoice();
        UUID accountId = document(invoice).accountId;
        UUID export = export(accountId, TODAY, TODAY, false, null);
        UUID later = fixtures.invoiceFor(accountId);

        handler.handle(job(export));

        DocumentExportEntity ready = find(export);
        assertThat(ready.documents).isEqualTo(1);
        assertThat(new String(storage.get(ready.csvKey), StandardCharsets.UTF_8))
                .contains(document(invoice).fullNumber())
                .doesNotContain(document(later).fullNumber());
    }

    @Test
    void aDeadExportLeavesNoFilesBehind() {
        UUID accountId = document(fixtures.invoice()).accountId;
        UUID id = export(accountId, TODAY, TODAY, true, null);
        DocumentExportEntity export = find(id);
        String base = "exports/%s/%s/%s".formatted(accountId, id, BuildDocumentExportHandler.fileName(export));
        // As an attempt that uploaded its files and died before recording them.
        storage.put(base + ".csv", new byte[] {1}, "text/csv");
        storage.put(base + ".zip", new byte[] {1}, "application/zip");

        handler.onDead(job(id), "Prueba");

        assertThat(find(id).status).isEqualTo(DocumentExportEntity.Status.FAILED);
        assertThat(((FakeDocumentStorage) storage).exists(base + ".csv")).isFalse();
        assertThat(((FakeDocumentStorage) storage).exists(base + ".zip")).isFalse();
    }

    @Test
    void aDocumentCreatedInTheMillisecondOfTheRequestIsIn() throws Exception {
        UUID invoice = fixtures.invoice();
        UUID accountId = document(invoice).accountId;
        // Same millisecond as the invoice, with the smallest random bits: a plain "id < export" would leave it out.
        UUID id = new UUID(invoice.getMostSignificantBits() & ~0xFFFL, 0x8000000000000000L);
        UUID export = export(id, accountId, TODAY, TODAY, false, null);

        handler.handle(job(export));

        assertThat(find(export).documents).isEqualTo(1);
    }

    @Test
    void createdUpToSitsBetweenItsMillisecondAndTheNext() {
        long millis = 1_765_000_000_000L;
        UUID highest = new UUID((millis << 16) | 0x7FFFL, 0xBFFFFFFFFFFFFFFFL);
        UUID next = new UUID(((millis + 1) << 16) | 0x7000L, 0x8000000000000000L);

        UUID bound = BuildDocumentExportHandler.createdUpTo(new UUID((millis << 16) | 0x7000L, 0x8000000000000000L));

        // Postgres orders uuids by their bytes: as their hex text.
        assertThat(highest.toString()).isLessThan(bound.toString());
        assertThat(bound.toString()).isLessThan(next.toString());
    }

    @Test
    void theZipWaitsForTheFilesOfAnAcceptedDocumentStillBeingDelivered() throws Exception {
        UUID invoice = fixtures.invoice();
        UUID accountId = document(invoice).accountId;
        QuarkusTransaction.requiringNew()
                .run(() -> DocumentEntity.<DocumentEntity>findById(invoice).status = DocumentStatus.ACCEPTED);
        UUID delivery = QuarkusTransaction.requiringNew()
                .call(() -> jobs.enqueue(JobTypes.DELIVER_DOCUMENT, invoice, accountId));
        UUID export = export(accountId, TODAY, TODAY, true, null);

        assertThatThrownBy(() -> handler.handle(job(export))).isInstanceOf(RetryLater.class);
        assertThat(find(export).status).isEqualTo(DocumentExportEntity.Status.PENDING);

        QuarkusTransaction.requiringNew().run(() -> JobEntity.<JobEntity>findById(delivery).status = "DONE");
        handler.handle(job(export));
        assertThat(find(export).status).isEqualTo(DocumentExportEntity.Status.READY);
    }

    @Test
    void numbersThatReadTheSameKeepTheirFilesApart() throws Exception {
        UUID first = fixtures.invoice();
        UUID accountId = document(first).accountId;
        UUID second = fixtures.invoiceFor(accountId);
        QuarkusTransaction.requiringNew().run(() -> {
            DocumentEntity a = DocumentEntity.findById(first);
            a.prefix = "A1";
            a.number = 23;
            DocumentEntity b = DocumentEntity.findById(second);
            b.prefix = "A";
            b.number = 123;
        });
        artifact(first, DocumentArtifactEntity.Kind.PDF, "A123.pdf", "primera");
        artifact(second, DocumentArtifactEntity.Kind.PDF, "A123.pdf", "segunda");
        UUID export = export(accountId, TODAY, TODAY, true, null);

        handler.handle(job(export));

        assertThat(entries(storage.get(find(export).zipKey)).values()).containsExactlyInAnyOrder("primera", "segunda");
    }

    @Test
    void theRequesterIsEmailedWhenTheExportIsReadyOrFails() throws Exception {
        UUID accountId = document(fixtures.invoice()).accountId;
        UUID ready = export(accountId, TODAY, TODAY, false, null);
        handler.handle(job(ready));

        NotificationEntity notice = notice(accountId, ready);
        assertThat(notice.data)
                .containsEntry("status", "READY")
                .containsEntry("documents", "1")
                .containsEntry("from", TODAY.toString())
                .containsEntry("files", "false")
                .containsEntry("availableUntil", TODAY.plusDays(7).toString());
        assertThat(notifications.load(notice.id).orElseThrow().recipients()).containsExactly("exporta@cetus.test");

        QuarkusTransaction.requiringNew().run(() -> DocumentExportEntity.forgetRequester(accountId, "user_export"));
        assertThat(notifications.load(notice.id).orElseThrow().recipients()).isEmpty();

        UUID failed = export(accountId, TODAY, TODAY, false, null);
        handler.onDead(job(failed), "S3 no responde");
        assertThat(find(failed).status).isEqualTo(DocumentExportEntity.Status.FAILED);
        assertThat(find(failed).failureReason).isEqualTo("S3 no responde");
        assertThat(notice(accountId, failed).data).containsEntry("status", "FAILED");
    }

    @Test
    void anExportNoLongerPendingIsLeftAsItIs() throws Exception {
        UUID accountId = document(fixtures.invoice()).accountId;
        UUID export = export(accountId, TODAY, TODAY, false, null);
        handler.onDead(job(export), "Prueba");

        handler.handle(job(export));
        handler.onDead(job(export), "Otra vez");

        DocumentExportEntity failed = find(export);
        assertThat(failed.status).isEqualTo(DocumentExportEntity.Status.FAILED);
        assertThat(failed.failureReason).isEqualTo("Prueba");
        assertThat(failed.csvKey).isNull();
    }

    private UUID export(UUID accountId, LocalDate from, LocalDate to, boolean files, DocumentType type) {
        return export(Ids.newId(), accountId, from, to, files, type);
    }

    private UUID export(UUID id, UUID accountId, LocalDate from, LocalDate to, boolean files, DocumentType type) {
        return QuarkusTransaction.requiringNew().call(() -> {
            // One export in progress per account: earlier ones of the test are done.
            DocumentExportEntity.<DocumentExportEntity>list(
                            "accountId = ?1 and status = ?2", accountId, DocumentExportEntity.Status.PENDING)
                    .forEach(open -> open.fail("Prueba"));
            DocumentExportEntity.flush();
            DocumentExportEntity export = new DocumentExportEntity();
            export.id = id;
            export.accountId = accountId;
            export.environment = Environment.TEST;
            export.issuedFrom = from;
            export.issuedTo = to;
            export.documentType = type;
            export.includeFiles = files;
            export.createdBy = "user_export";
            export.createdByEmail = "exporta@cetus.test";
            export.persist();
            return export.id;
        });
    }

    private void artifact(UUID documentId, DocumentArtifactEntity.Kind kind, String name, String content) {
        String key = "documents/test/900123456/" + documentId + "/" + name;
        storage.put(key, content.getBytes(StandardCharsets.UTF_8), "application/octet-stream");
        QuarkusTransaction.requiringNew().run(() -> {
            DocumentArtifactEntity artifact = new DocumentArtifactEntity();
            artifact.id = Ids.newId();
            artifact.documentId = documentId;
            artifact.kind = kind;
            artifact.s3Key = key;
            artifact.sha256 = "0".repeat(64);
            artifact.sizeBytes = content.length();
            artifact.contentType = "application/octet-stream";
            artifact.persist();
        });
    }

    private static Map<String, String> entries(byte[] zip) throws IOException {
        Map<String, String> entries = new LinkedHashMap<>();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
            for (ZipEntry entry = in.getNextEntry(); entry != null; entry = in.getNextEntry()) {
                entries.put(entry.getName(), new String(in.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        return entries;
    }

    private static NotificationEntity notice(UUID accountId, UUID export) {
        return QuarkusTransaction.requiringNew()
                .call(() -> NotificationEntity.<NotificationEntity>find(
                                "accountId = ?1 and kind = ?2 and dedupKey = ?3",
                                accountId,
                                NotificationKind.EXPORT_FINISHED.name(),
                                "export_finished:" + export)
                        .singleResult());
    }

    private static JobEntity job(UUID export) {
        JobEntity job = new JobEntity();
        job.id = Ids.newId();
        job.referenceId = export;
        return job;
    }

    private static DocumentExportEntity find(UUID id) {
        return QuarkusTransaction.requiringNew().call(() -> DocumentExportEntity.findById(id));
    }

    private static DocumentEntity document(UUID id) {
        return QuarkusTransaction.requiringNew().call(() -> DocumentEntity.findById(id));
    }
}
