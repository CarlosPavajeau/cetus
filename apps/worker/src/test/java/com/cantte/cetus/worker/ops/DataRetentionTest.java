package com.cantte.cetus.worker.ops;

import static org.assertj.core.api.Assertions.assertThat;

import com.cantte.cetus.aws.DocumentStorage;
import com.cantte.cetus.domain.Ids;
import com.cantte.cetus.domain.model.Environment;
import com.cantte.cetus.notifications.NotificationKind;
import com.cantte.cetus.persistence.entity.AccountEntity;
import com.cantte.cetus.persistence.entity.DocumentArtifactEntity;
import com.cantte.cetus.persistence.entity.DocumentBatchEntity;
import com.cantte.cetus.persistence.entity.DocumentEntity;
import com.cantte.cetus.persistence.entity.DocumentExportEntity;
import com.cantte.cetus.persistence.entity.NotificationEntity;
import com.cantte.cetus.persistence.entity.SupportAttachmentEntity;
import com.cantte.cetus.persistence.entity.SupportTicketEntity;
import com.cantte.cetus.persistence.entity.WebhookEventEntity;
import com.cantte.cetus.webhooks.WebhookPublisher;
import com.cantte.cetus.worker.exports.BuildDocumentExportHandler;
import com.cantte.cetus.worker.handlers.DeliverDocumentHandler;
import com.cantte.cetus.worker.handlers.ProcessDocumentHandler;
import com.cantte.cetus.worker.support.FakeDocumentStorage;
import com.cantte.cetus.worker.support.WorkerFixtures;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

@QuarkusTest
class DataRetentionTest {

    @Inject
    DataRetention retention;

    @Inject
    EntityManager em;

    @Inject
    WorkerFixtures fixtures;

    @Inject
    WebhookPublisher webhooks;

    @Inject
    ProcessDocumentHandler processor;

    @Inject
    DeliverDocumentHandler delivery;

    @Inject
    DocumentStorage documentStorage;

    private FakeDocumentStorage storage;

    @BeforeEach
    void storage() {
        storage = (FakeDocumentStorage) documentStorage;
    }

    @Test
    void deletesOnlyWhatIsPastItsRetention() {
        OffsetDateTime now = OffsetDateTime.now();
        UUID account = account();
        UUID apiKey = apiKey(account);
        List<UUID> oldRequests = List.of(
                request(account, apiKey, now.minusDays(31)),
                request(account, apiKey, now.minusDays(40)),
                request(account, apiKey, now.minusDays(90)));
        UUID recentRequest = request(account, apiKey, now.minusDays(29));
        idempotencyKey(account, "expired", now.minusMinutes(1));
        idempotencyKey(account, "valid", now.plusHours(1));
        UUID oldDone = job("DONE", now.minusDays(8));
        UUID recentDone = job("DONE", now.minusDays(6));
        UUID oldDead = job("DEAD", now.minusDays(400));
        UUID oldPending = job("PENDING", now.minusDays(30));
        UUID oldProcessed = inboundEvent("PROCESSED", now.minusDays(31));
        UUID oldIgnored = inboundEvent("IGNORED", now.minusDays(31));
        UUID oldFailed = inboundEvent("FAILED", now.minusDays(31));
        UUID veryOldFailed = inboundEvent("FAILED", now.minusDays(61));
        UUID recentProcessed = inboundEvent("PROCESSED", now.minusDays(29));

        retention.run();

        assertThat(existing("api_key_requests", oldRequests)).isEmpty();
        assertThat(existing("api_key_requests", List.of(recentRequest))).containsExactly(recentRequest);
        assertThat(idempotencyKeys(account)).containsExactly("valid");
        assertThat(existing("jobs", List.of(oldDone, recentDone, oldDead, oldPending)))
                .containsExactlyInAnyOrder(recentDone, oldDead, oldPending);
        // A failed event stays twice as long, for a person to look at and queue again.
        assertThat(existing(
                        "inbound_webhook_events",
                        List.of(oldProcessed, oldIgnored, oldFailed, veryOldFailed, recentProcessed)))
                .containsExactlyInAnyOrder(oldFailed, recentProcessed);
    }

    private UUID inboundEvent(String status, OffsetDateTime receivedAt) {
        return QuarkusTransaction.requiringNew().call(() -> (UUID) em.createNativeQuery("""
                                INSERT INTO billing.inbound_webhook_events
                                    (provider, event_id, event_type, payload, status, received_at)
                                VALUES ('RESEND', :eventId, 'email.delivered', '{}', :status, :receivedAt)
                                RETURNING id
                                """, UUID.class)
                .setParameter("eventId", "msg_" + UUID.randomUUID())
                .setParameter("status", status)
                .setParameter("receivedAt", receivedAt)
                .getSingleResult());
    }

    @Test
    void attachmentsOfTicketsNeverSentGoAfterADay() {
        UUID account = account();
        UUID ticket = QuarkusTransaction.requiringNew().call(() -> {
            SupportTicketEntity entity = new SupportTicketEntity();
            entity.id = Ids.newId();
            entity.number = SupportTicketEntity.nextNumber();
            entity.accountId = account;
            entity.userId = "user_" + UUID.randomUUID();
            entity.userEmail = "persona@cliente.test";
            entity.priority = SupportTicketEntity.Priority.LOW;
            entity.message = "Hola";
            entity.persist();
            return entity.id;
        });
        UUID unsent = attachment(account, null, OffsetDateTime.now().minusDays(2));
        UUID recent = attachment(account, null, OffsetDateTime.now().minusHours(2));
        UUID sent = attachment(account, ticket, OffsetDateTime.now().minusDays(2));

        retention.run();

        assertThat(existing("support_attachments", List.of(unsent, recent, sent)))
                .containsExactlyInAnyOrder(recent, sent);
        assertThat(storage.exists("support/" + account + "/" + unsent)).isFalse();
        assertThat(storage.exists("support/" + account + "/" + recent)).isTrue();
    }

    @Test
    void documentExportsGoWithTheirFilesOnceTheyExpire() {
        UUID account = account();
        UUID expired = export(
                account, DocumentExportEntity.Status.READY, OffsetDateTime.now().minusDays(8));
        UUID failedLongAgo = export(
                account,
                DocumentExportEntity.Status.FAILED,
                OffsetDateTime.now().minusDays(8));
        UUID current = export(
                account, DocumentExportEntity.Status.READY, OffsetDateTime.now().minusDays(6));
        UUID pending = export(account, DocumentExportEntity.Status.PENDING, null);

        retention.run();

        assertThat(existing("document_exports", List.of(expired, failedLongAgo, current, pending)))
                .containsExactlyInAnyOrder(current, pending);
        assertThat(storage.exists("exports/" + expired + ".csv")).isFalse();
        assertThat(storage.exists("exports/" + expired + ".zip")).isFalse();
        assertThat(storage.exists("exports/" + current + ".csv")).isTrue();
        assertThat(storage.exists("exports/" + current + ".zip")).isTrue();
    }

    @Test
    void aReadyExportGoesByTheDeadlineItsRequesterWasGiven() {
        UUID account = account();
        UUID due = export(
                account, DocumentExportEntity.Status.READY, OffsetDateTime.now().minusDays(2));
        QuarkusTransaction.requiringNew()
                .run(() -> DocumentExportEntity.<DocumentExportEntity>findById(due).expiresAt =
                        OffsetDateTime.now().minusMinutes(1));

        retention.run();

        assertThat(existing("document_exports", List.of(due))).isEmpty();
        assertThat(storage.exists("exports/" + due + ".csv")).isFalse();
    }

    @Test
    void aFailedExportTakesTheFilesItsAttemptsLeftUnrecorded() {
        UUID account = account();
        UUID failed = export(
                account,
                DocumentExportEntity.Status.FAILED,
                OffsetDateTime.now().minusDays(8));
        DocumentExportEntity row = QuarkusTransaction.requiringNew().call(() -> DocumentExportEntity.findById(failed));
        List<String> keys = BuildDocumentExportHandler.fileKeys(account, failed, row.issuedFrom, row.issuedTo);
        keys.forEach(key -> storage.put(key, new byte[] {1}, "text/csv"));

        retention.run();

        assertThat(existing("document_exports", List.of(failed))).isEmpty();
        keys.forEach(key -> assertThat(storage.exists(key)).isFalse());
    }

    @Test
    void anExportStuckInProgressFailsSoTheAccountCanAskForAnother() {
        UUID account = account();
        UUID stuck = export(account, DocumentExportEntity.Status.PENDING, null);
        // One export in progress per account: the recent one is of another account.
        UUID running = export(account(), DocumentExportEntity.Status.PENDING, null);
        QuarkusTransaction.requiringNew()
                .run(() -> em.createNativeQuery(
                                "UPDATE billing.document_exports SET created_at = now() - interval '2 days' WHERE id = :id")
                        .setParameter("id", stuck)
                        .executeUpdate());

        retention.run();

        List<Object[]> rows = QuarkusTransaction.requiringNew()
                .call(() -> em.createNativeQuery(
                                "SELECT id, status FROM billing.document_exports WHERE id IN (:ids)", Object[].class)
                        .setParameter("ids", List.of(stuck, running))
                        .getResultList());
        assertThat(rows)
                .extracting(row -> row[0] + ":" + row[1])
                .containsExactlyInAnyOrder(stuck + ":FAILED", running + ":PENDING");
        long notices = QuarkusTransaction.requiringNew()
                .call(() -> NotificationEntity.count(
                        "kind = ?1 and dedupKey = ?2",
                        NotificationKind.EXPORT_FINISHED.name(),
                        "export_finished:" + stuck));
        assertThat(notices).isEqualTo(1);
    }

    @Test
    void anAttachmentWhoseFileCouldNotBeDeletedStaysForTheNextRun() {
        UUID account = account();
        UUID stuck = attachment(account, null, OffsetDateTime.now().minusDays(2));
        String key = "support/" + account + "/" + stuck;
        // A retained object refuses deletion, as S3 does when it fails.
        storage.putRetained(key, new byte[] {1}, "image/png");
        try {
            retention.run();

            assertThat(existing("support_attachments", List.of(stuck))).containsExactly(stuck);
            assertThat(storage.exists(key)).isTrue();
        } finally {
            storage.release(key);
        }

        retention.run();

        assertThat(existing("support_attachments", List.of(stuck))).isEmpty();
        assertThat(storage.exists(key)).isFalse();
    }

    private UUID attachment(UUID account, UUID ticket, OffsetDateTime createdAt) {
        UUID id = Ids.newId();
        String key = "support/" + account + "/" + id;
        storage.put(key, new byte[] {1}, "image/png");
        QuarkusTransaction.requiringNew().run(() -> {
            SupportAttachmentEntity entity = new SupportAttachmentEntity();
            entity.id = id;
            entity.accountId = account;
            entity.ticketId = ticket;
            entity.fileName = "a.png";
            entity.contentType = "image/png";
            entity.size = 1;
            entity.storageKey = key;
            entity.persistAndFlush();
            em.createNativeQuery("UPDATE billing.support_attachments SET created_at = :createdAt WHERE id = :id")
                    .setParameter("createdAt", createdAt)
                    .setParameter("id", id)
                    .executeUpdate();
        });
        return id;
    }

    @Test
    void sandboxDocumentsGoWithTheirRecordsAndFilesAfterTenDays() {
        // Accepted with a notification rule, so it also leaves a row in document_dian_rules.
        UUID invoice = fixtures.sandboxInvoice("1000000001");
        fixtures.webhookEndpoint(invoice, Environment.SANDBOX, "http://localhost:4000/hooks");
        processAndDeliver(invoice);
        UUID note = fixtures.creditNote(invoice);
        processAndDeliver(note);
        UUID recent = fixtures.sandboxInvoiceFor(document(invoice).accountId);
        UUID testInvoice = fixtures.invoice();
        age(invoice, 11);
        age(testInvoice, 400);
        List<String> files = new ArrayList<>(files(invoice));
        files.addAll(files(note));
        assertThat(files)
                .isNotEmpty()
                .allSatisfy(key -> assertThat(storage.exists(key)).isTrue());
        List<UUID> webhookJobs = webhookJobs(invoice);
        assertThat(webhookJobs).isNotEmpty();
        assertThat(count("document_dian_rules", List.of(invoice, note))).isPositive();

        retention.run();

        // The note goes with its expired invoice, though it is recent: the bucket expires the invoice's files
        // either way. A recent document stays, and TEST documents are never deleted.
        assertThat(existing("documents", List.of(invoice, note, recent, testInvoice)))
                .containsExactlyInAnyOrder(recent, testInvoice);
        assertThat(files).noneSatisfy(key -> assertThat(storage.exists(key)).isTrue());
        assertThat(count("dian_submissions", List.of(invoice, note))).isZero();
        assertThat(count("document_dian_rules", List.of(invoice, note))).isZero();
        assertThat(existing("jobs", webhookJobs)).isEmpty();
    }

    @Test
    void sandboxBatchEventsGoWithTheirDeliveriesAfterTenDays() {
        DocumentEntity sandbox = document(fixtures.sandboxInvoice("1000000002"));
        fixtures.webhookEndpoint(sandbox.id, Environment.SANDBOX, "http://localhost:4000/hooks", "batch.completed");
        DocumentEntity test = document(fixtures.invoice());
        fixtures.webhookEndpoint(test.id, Environment.TEST, "http://localhost:4000/hooks", "batch.completed");
        UUID expired = batchEvent(sandbox);
        UUID recent = batchEvent(sandbox);
        UUID testEvent = batchEvent(test);
        ageEvent(expired, 11);
        ageEvent(testEvent, 400);
        List<UUID> expiredJobs = eventJobs(expired);
        assertThat(expiredJobs).hasSize(1);

        retention.run();

        assertThat(existing("webhook_events", List.of(expired, recent, testEvent)))
                .containsExactlyInAnyOrder(recent, testEvent);
        assertThat(eventJobs(recent)).hasSize(1);
        assertThat(existing("jobs", expiredJobs)).isEmpty();
    }

    private UUID batchEvent(DocumentEntity from) {
        return QuarkusTransaction.requiringNew().call(() -> {
            DocumentBatchEntity batch = new DocumentBatchEntity();
            batch.id = Ids.newId();
            batch.accountId = from.accountId;
            batch.issuerId = from.issuerId;
            batch.environment = from.environment;
            batch.source = DocumentBatchEntity.Source.API;
            batch.items = 1;
            batch.status = DocumentBatchEntity.Status.COMPLETED;
            batch.completedAt = OffsetDateTime.now();
            batch.persistAndFlush();
            webhooks.publishBatch(batch, new DocumentBatchEntity.Counts(0, 0, 0, 0, 0));
            return WebhookEventEntity.<WebhookEventEntity>find("batchId", batch.id)
                    .singleResult()
                    .id;
        });
    }

    private void ageEvent(UUID eventId, int days) {
        QuarkusTransaction.requiringNew()
                .run(() -> em.createNativeQuery(
                                "UPDATE billing.webhook_events SET created_at = now() - make_interval(days => :days) WHERE id = :id")
                        .setParameter("days", days)
                        .setParameter("id", eventId)
                        .executeUpdate());
    }

    @SuppressWarnings("unchecked")
    private List<UUID> eventJobs(UUID eventId) {
        return QuarkusTransaction.requiringNew()
                .call(() -> em.createNativeQuery("""
                        SELECT j.id FROM billing.jobs j
                        JOIN billing.webhook_deliveries d ON d.id = j.reference_id
                        WHERE d.event_id = :event
                        """, UUID.class)
                        .setParameter("event", eventId)
                        .getResultList());
    }

    private long count(String table, List<UUID> documentIds) {
        return QuarkusTransaction.requiringNew()
                .call(() -> ((Number) em.createNativeQuery(
                                        "SELECT count(*) FROM billing." + table + " WHERE document_id IN (:ids)")
                                .setParameter("ids", documentIds)
                                .getSingleResult())
                        .longValue());
    }

    private void processAndDeliver(UUID documentId) {
        processor.handle(fixtures.job(documentId, 1));
        delivery.handle(fixtures.job(documentId, 1));
    }

    /** The DELIVER_WEBHOOK jobs of the document's events: they refer to a webhook delivery, not to it. */
    @SuppressWarnings("unchecked")
    private List<UUID> webhookJobs(UUID documentId) {
        return QuarkusTransaction.requiringNew()
                .call(() -> em.createNativeQuery("""
                        SELECT j.id FROM billing.jobs j
                        JOIN billing.webhook_deliveries d ON d.id = j.reference_id
                        JOIN billing.webhook_events e ON e.id = d.event_id
                        WHERE j.job_type = 'DELIVER_WEBHOOK' AND e.document_id = :document
                        """, UUID.class)
                        .setParameter("document", documentId)
                        .getResultList());
    }

    private static DocumentEntity document(UUID id) {
        return QuarkusTransaction.requiringNew().call(() -> DocumentEntity.findById(id));
    }

    private void age(UUID documentId, int days) {
        QuarkusTransaction.requiringNew()
                .run(() -> em.createNativeQuery(
                                "UPDATE billing.documents SET created_at = now() - make_interval(days => :days) WHERE id = :id")
                        .setParameter("days", days)
                        .setParameter("id", documentId)
                        .executeUpdate());
    }

    private List<String> files(UUID documentId) {
        return QuarkusTransaction.requiringNew()
                .call(() -> DocumentArtifactEntity.listByDocument(documentId).stream()
                        .map(artifact -> artifact.s3Key)
                        .toList());
    }

    @Test
    void noticesGoAfterAYearUnlessTheirKeyStillHoldsBackARepeat() {
        OffsetDateTime now = OffsetDateTime.now();
        UUID documentId = fixtures.invoice();
        DocumentEntity document = QuarkusTransaction.requiringNew().call(() -> DocumentEntity.findById(documentId));
        UUID account = document.accountId;
        UUID range = document.numberingRangeId;
        UUID oldCertificate =
                notice(account, "CERTIFICATE_EXPIRING", "cert_expiring:" + Ids.newId() + ":7d", now.minusDays(400));
        UUID recent = notice(account, "ACCOUNT_SUSPENDED", "account_suspended:" + account + ":1", now.minusDays(300));
        UUID activeRange = notice(account, "RANGE_RUNNING_OUT", "range_usage:" + range + ":80", now.minusDays(400));
        UUID goneRange = notice(account, "RANGE_RUNNING_OUT", "range_usage:" + Ids.newId() + ":95", now.minusDays(400));

        retention.run();

        assertThat(existing("notification_log", List.of(oldCertificate, recent, activeRange, goneRange)))
                .containsExactlyInAnyOrder(recent, activeRange);

        // Once the range is used up, its notice can go: it will not cross 80 % again.
        QuarkusTransaction.requiringNew()
                .run(() -> em.createNativeQuery(
                                "UPDATE billing.numbering_ranges SET status = 'EXHAUSTED' WHERE id = :id")
                        .setParameter("id", range)
                        .executeUpdate());
        retention.run();
        assertThat(existing("notification_log", List.of(activeRange))).isEmpty();
    }

    @Test
    void aShortRetentionStillKeepsTheNoticesThatHoldBackAnExpiryReminder() {
        OffsetDateTime now = OffsetDateTime.now();
        UUID account = account();
        // Still requested every day until its certificate reaches 7 days.
        UUID thirtyDays =
                notice(account, "CERTIFICATE_EXPIRING", "cert_expiring:" + Ids.newId() + ":30d", now.minusDays(20));
        UUID older =
                notice(account, "CERTIFICATE_EXPIRING", "cert_expiring:" + Ids.newId() + ":30d", now.minusDays(40));
        retention.run(Duration.ofDays(7));

        assertThat(existing("notification_log", List.of(thirtyDays, older))).containsExactly(thirtyDays);
    }

    private UUID notice(UUID account, String kind, String key, OffsetDateTime at) {
        UUID id = Ids.newId();
        QuarkusTransaction.requiringNew()
                .run(() -> em.createNativeQuery("""
                        INSERT INTO billing.notification_log (id, account_id, kind, dedup_key, status, created_at)
                        VALUES (:id, :account, :kind, :key, 'SENT', :at)
                        """)
                        .setParameter("id", id)
                        .setParameter("account", account)
                        .setParameter("kind", kind)
                        .setParameter("key", key)
                        .setParameter("at", at)
                        .executeUpdate());
        return id;
    }

    private UUID export(UUID account, DocumentExportEntity.Status status, OffsetDateTime completedAt) {
        UUID id = Ids.newId();
        if (status == DocumentExportEntity.Status.READY) {
            storage.put("exports/" + id + ".csv", new byte[] {1}, "text/csv");
            storage.put("exports/" + id + ".zip", new byte[] {1}, "application/zip");
        }
        QuarkusTransaction.requiringNew().run(() -> {
            DocumentExportEntity export = new DocumentExportEntity();
            export.id = id;
            export.accountId = account;
            export.environment = Environment.TEST;
            export.issuedFrom = LocalDate.now().minusDays(30);
            export.issuedTo = LocalDate.now();
            export.includeFiles = true;
            export.createdByEmail = "exporta@cetus.test";
            switch (status) {
                case READY -> export.ready(1, "exports/" + id + ".csv", "exports/" + id + ".zip", Duration.ofDays(7));
                case FAILED -> export.fail("Prueba");
                case PENDING -> {
                    // Still in progress: nothing to record.
                }
            }
            export.completedAt = completedAt;
            if (export.expiresAt != null) {
                export.expiresAt = completedAt.plusDays(7);
            }
            export.persist();
        });
        return id;
    }

    private UUID account() {
        return QuarkusTransaction.requiringNew().call(() -> {
            AccountEntity account = new AccountEntity();
            account.id = Ids.newId();
            account.organizationId = "org_" + account.id;
            account.name = "Retención SAS";
            account.persist();
            return account.id;
        });
    }

    private UUID apiKey(UUID account) {
        UUID id = Ids.newId();
        execute("""
                INSERT INTO billing.api_keys (id, account_id, environment, name, key_prefix, key_hash)
                VALUES (:id, :account, 'TEST', 'ERP', 'cetus_test_', :hash)
                """, id, account, "hash-" + id);
        return id;
    }

    private UUID request(UUID account, UUID apiKey, OffsetDateTime at) {
        UUID id = Ids.newId();
        QuarkusTransaction.requiringNew()
                .run(() -> em.createNativeQuery("""
                        INSERT INTO billing.api_key_requests (id, account_id, api_key_id, method, path, status,
                                                              duration_ms, created_at)
                        VALUES (:id, :account, :key, 'POST', '/v1/invoices', 202, 12, :at)
                        """)
                        .setParameter("id", id)
                        .setParameter("account", account)
                        .setParameter("key", apiKey)
                        .setParameter("at", at)
                        .executeUpdate());
        return id;
    }

    private void idempotencyKey(UUID account, String key, OffsetDateTime expiresAt) {
        QuarkusTransaction.requiringNew()
                .run(() -> em.createNativeQuery("""
                        INSERT INTO billing.idempotency_keys (account_id, environment, idem_key, request_hash, status, expires_at)
                        VALUES (:account, 'TEST', :key, 'hash', 'COMPLETED', :expires)
                        """)
                        .setParameter("account", account)
                        .setParameter("key", key)
                        .setParameter("expires", expiresAt)
                        .executeUpdate());
    }

    private UUID job(String status, OffsetDateTime updatedAt) {
        UUID id = Ids.newId();
        QuarkusTransaction.requiringNew()
                .run(() -> em.createNativeQuery("""
                        INSERT INTO billing.jobs (id, job_type, status, run_at, created_at, updated_at)
                        VALUES (:id, 'DELIVER_WEBHOOK', :status, :at, :at, :at)
                        """)
                        .setParameter("id", id)
                        .setParameter("status", status)
                        .setParameter("at", updatedAt)
                        .executeUpdate());
        return id;
    }

    private void execute(String sql, UUID id, UUID account, String hash) {
        QuarkusTransaction.requiringNew()
                .run(() -> em.createNativeQuery(sql)
                        .setParameter("id", id)
                        .setParameter("account", account)
                        .setParameter("hash", hash)
                        .executeUpdate());
    }

    @SuppressWarnings("unchecked")
    private List<UUID> existing(String table, List<UUID> ids) {
        return QuarkusTransaction.requiringNew()
                .call(() -> em.createNativeQuery("SELECT id FROM billing." + table + " WHERE id IN (:ids)", UUID.class)
                        .setParameter("ids", ids)
                        .getResultList());
    }

    @SuppressWarnings("unchecked")
    private List<String> idempotencyKeys(UUID account) {
        return QuarkusTransaction.requiringNew()
                .call(() -> em.createNativeQuery(
                                "SELECT idem_key FROM billing.idempotency_keys WHERE account_id = :account",
                                String.class)
                        .setParameter("account", account)
                        .getResultList());
    }
}
