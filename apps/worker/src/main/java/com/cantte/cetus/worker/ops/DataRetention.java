package com.cantte.cetus.worker.ops;

import com.cantte.cetus.aws.DocumentStorage;
import com.cantte.cetus.persistence.entity.NumberingRangeEntity;
import com.cantte.cetus.worker.exports.BuildDocumentExportHandler;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.scheduler.Scheduled;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Stream;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

/**
 * Deletes what is only kept for a while, once a day while traffic is low:
 * <ul>
 *     <li>API key requests older than {@code cetus.retention.api-key-requests} (one row per /v1 request; the
 *     console shows the last 24 hours);</li>
 *     <li>expired idempotency keys (24 hours after their request);</li>
 *     <li>DONE jobs older than {@code cetus.retention.done-jobs}. DEAD jobs stay: they are few, a document's
 *     timeline shows them and the ops alerts are about them.</li>
 *     <li>notices older than {@code cetus.retention.notifications}, except those whose dedup key still
 *     holds back a repeat: a range at 80 % or 95 % stays there while it is active, so its notice stays too.
 *     The other keys name something that does not come back (an expiry already past, a day, a moment).</li>
 *     <li>SANDBOX documents older than {@code cetus.retention.sandbox-documents}, with everything about them
 *     (submissions, deliveries, webhook events, jobs) and their files in S3, stored without Object Lock for
 *     this. They have no fiscal value; an invoice goes with the notes that refer to it, however recent, so no
 *     document outlives the bucket's lifecycle rule on its files. The webhook events of SANDBOX batches go
 *     after the same time, with their deliveries.</li>
 *     <li>support attachments older than {@code cetus.retention.support-attachments} that no ticket took: the
 *     person uploaded them and never sent the ticket.</li>
 *     <li>provider events (Resend, Wompi) processed or ignored more than
 *     {@code cetus.retention.inbound-webhook-events} ago, and failed ones twice that long ago: they stay a while
 *     for a person to look at and queue again. A payment keeps its transaction in payment_transactions.</li>
 * </ul>
 * In batches of {@code cetus.retention.batch-size}, each in its own short transaction, so a large backlog
 * never holds locks or writes a huge transaction. Two replicas running it at once only share the work.
 */
@ApplicationScoped
public class DataRetention {

    private static final Logger LOG = Logger.getLogger(DataRetention.class);
    /**
     * The shortest retention of the notices: a certificate or a resolution keeps requesting its 30-day notice
     * every day until it reaches the 7-day mark, so a shorter one would send that notice again.
     */
    static final Duration MIN_NOTIFICATIONS = Duration.ofDays(
            Math.max(AccountHealthChecks.CERTIFICATE_DAYS.getFirst(), AccountHealthChecks.RESOLUTION_DAYS.getFirst())
                    + 1);

    /** What refers to a document, in the order the foreign keys let it go, and the document last. */
    private static final String STUCK_EXPORTS = """
            SELECT id FROM billing.document_exports WHERE status = 'PENDING' AND created_at < :before
            """;

    /** Ready ones by the deadline their requester was given; failed ones, with no files to download, by age. */
    private static final String EXPIRED_EXPORTS = """
            SELECT id, csv_key, zip_key, account_id, issued_from::text, issued_to::text
            FROM billing.document_exports
            WHERE (status = 'READY' AND expires_at < now()) OR (status = 'FAILED' AND completed_at < :before)
            LIMIT :limit
            FOR UPDATE SKIP LOCKED
            """;

    private static final List<String> SANDBOX_DOCUMENT_ROWS = List.of(
            "DELETE FROM billing.jobs WHERE reference_id IN (SELECT d.id FROM billing.webhook_deliveries d "
                    + "JOIN billing.webhook_events e ON e.id = d.event_id WHERE e.document_id IN (:ids))",
            "DELETE FROM billing.webhook_deliveries WHERE event_id IN "
                    + "(SELECT id FROM billing.webhook_events WHERE document_id IN (:ids))",
            "DELETE FROM billing.webhook_events WHERE document_id IN (:ids)",
            "DELETE FROM billing.document_deliveries WHERE document_id IN (:ids)",
            "DELETE FROM billing.dian_submissions WHERE document_id IN (:ids)",
            "DELETE FROM billing.document_dian_rules WHERE document_id IN (:ids)",
            "DELETE FROM billing.document_artifacts WHERE document_id IN (:ids)",
            "DELETE FROM billing.jobs WHERE reference_id IN (:ids)",
            "DELETE FROM billing.documents WHERE id IN (:ids)");

    /** What refers to a batch's webhook event, in the order the foreign keys let it go, and the event last. */
    private static final List<String> SANDBOX_BATCH_EVENT_ROWS = List.of(
            "DELETE FROM billing.jobs WHERE reference_id IN "
                    + "(SELECT id FROM billing.webhook_deliveries WHERE event_id IN (:ids))",
            "DELETE FROM billing.webhook_deliveries WHERE event_id IN (:ids)",
            "DELETE FROM billing.webhook_events WHERE id IN (:ids)");

    /** The most keys one S3 DeleteObjects request takes. */
    static final int S3_DELETE_MAX = 1000;

    @Inject
    BuildDocumentExportHandler exportHandler;

    @Inject
    EntityManager em;

    @ConfigProperty(name = "cetus.retention.api-key-requests")
    Duration apiKeyRequests;

    @ConfigProperty(name = "cetus.retention.done-jobs")
    Duration doneJobs;

    @ConfigProperty(name = "cetus.retention.notifications")
    Duration notifications;

    @ConfigProperty(name = "cetus.retention.sandbox-documents")
    Duration sandboxDocuments;

    @ConfigProperty(name = "cetus.retention.support-attachments")
    Duration supportAttachments;

    @ConfigProperty(name = "cetus.retention.inbound-webhook-events")
    Duration inboundWebhookEvents;

    @ConfigProperty(name = "cetus.retention.leads")
    Duration leads;

    @ConfigProperty(name = "cetus.exports.retention")
    Duration exports;

    @ConfigProperty(name = "cetus.exports.pending-max")
    Duration exportsPendingMax;

    @ConfigProperty(name = "cetus.retention.batch-size")
    int batchSize;

    @Inject
    DocumentStorage storage;

    @Scheduled(
            cron = "${cetus.retention.cron}",
            timeZone = "America/Bogota",
            concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    void scheduled() {
        run();
    }

    /** Deletes everything past its retention; returns how many rows of each table. */
    public Map<String, Long> run() {
        return run(notifications);
    }

    /** {@link #run()} with another retention for the notices (tests). */
    Map<String, Long> run(Duration notifications) {
        OffsetDateTime now = OffsetDateTime.now();
        Map<String, Long> deleted = new LinkedHashMap<>();
        deleted.put(
                "api_key_requests",
                deleteInBatches("api_key_requests", "created_at < :before", now.minus(apiKeyRequests)));
        deleted.put("idempotency_keys", deleteInBatches("idempotency_keys", "expires_at < :before", now));
        deleted.put("jobs", deleteInBatches("jobs", "status = 'DONE' AND updated_at < :before", now.minus(doneJobs)));
        // The range id is cast only for range notices (CASE keeps the cast from other keys), and compared as
        // a uuid so the lookup uses the primary key.
        deleted.put(
                "notification_log",
                deleteInBatches(
                        "notification_log",
                        """
                created_at < :before AND NOT (kind = 'RANGE_RUNNING_OUT' AND EXISTS (
                    SELECT 1 FROM billing.numbering_ranges r
                    WHERE r.id = CASE WHEN kind = 'RANGE_RUNNING_OUT'
                                      THEN CAST(split_part(dedup_key, ':', 2) AS uuid) END
                      AND %s))
                """.formatted(NumberingRangeEntity.sqlUsable(
                                "r", "(now() AT TIME ZONE 'America/Bogota')::date")),
                        now.minus(atLeastTheMinimum(notifications))));
        deleted.put(
                "inbound_webhook_events",
                deleteInBatches(
                        "inbound_webhook_events",
                        "status IN ('PROCESSED', 'IGNORED') AND received_at < :before",
                        now.minus(inboundWebhookEvents)));
        deleted.merge(
                "inbound_webhook_events",
                deleteInBatches(
                        "inbound_webhook_events",
                        "status = 'FAILED' AND received_at < :before",
                        now.minus(inboundWebhookEvents.multipliedBy(2))),
                Long::sum);
        deleted.put("leads", deleteInBatches("leads", "created_at < :before", now.minus(leads)));
        deleted.put("sandbox_documents", deleteSandboxDocuments(now.minus(sandboxDocuments)));
        deleted.put("sandbox_batch_events", deleteSandboxBatchEvents(now.minus(sandboxDocuments)));
        deleted.put("support_attachments", deleteUnsentAttachments(now.minus(supportAttachments)));
        failStuckExports(now.minus(exportsPendingMax));
        deleted.put("document_exports", deleteExpiredExports(now.minus(exports)));
        LOG.infof("Data retention deleted %s", deleted);
        return deleted;
    }

    private static Duration atLeastTheMinimum(Duration notifications) {
        if (notifications.compareTo(MIN_NOTIFICATIONS) < 0) {
            LOG.warnf(
                    "cetus.retention.notifications=%s is shorter than %s, which notices need so they are not "
                            + "sent again; using %s",
                    notifications, MIN_NOTIFICATIONS, MIN_NOTIFICATIONS);
            return MIN_NOTIFICATIONS;
        }
        return notifications;
    }

    /** The webhook events of SANDBOX batches, which would otherwise outlive the batches' documents. */
    private long deleteSandboxBatchEvents(OffsetDateTime before) {
        long total = 0;
        int deleted;
        do {
            deleted = QuarkusTransaction.requiringNew().call(() -> {
                @SuppressWarnings("unchecked")
                List<UUID> expired = em.createNativeQuery("""
                                SELECT id FROM billing.webhook_events
                                WHERE batch_id IS NOT NULL AND environment = 'SANDBOX' AND created_at < :before
                                LIMIT :limit
                                """, UUID.class)
                        .setParameter("before", before)
                        .setParameter("limit", batchSize)
                        .getResultList();
                if (expired.isEmpty()) {
                    return 0;
                }
                for (String statement : SANDBOX_BATCH_EVENT_ROWS) {
                    em.createNativeQuery(statement).setParameter("ids", expired).executeUpdate();
                }
                return expired.size();
            });
            total += deleted;
        } while (deleted > 0);
        return total;
    }

    /**
     * One batch per transaction: the rows go first, then the batch's files. A file left behind when S3 fails
     * is caught by the bucket's lifecycle rule on documents/sandbox/.
     */
    private long deleteSandboxDocuments(OffsetDateTime before) {
        long total = 0;
        int batch;
        do {
            List<String> keys = new ArrayList<>();
            batch = QuarkusTransaction.requiringNew().call(() -> {
                @SuppressWarnings("unchecked")
                // Locked like a note's creation locks its invoice (DocumentEntity.lockForAccount): a note being
                // issued on one of them commits before its notes are read below, or finds the invoice gone.
                List<UUID> expired = em.createNativeQuery("""
                                SELECT id FROM billing.documents
                                WHERE environment = 'SANDBOX' AND created_at < :before
                                LIMIT :limit
                                FOR UPDATE
                                """, UUID.class)
                        .setParameter("before", before)
                        .setParameter("limit", batchSize)
                        .getResultList();
                if (expired.isEmpty()) {
                    return 0;
                }
                // Their notes go with them; one statement deletes both, so the reference holds until it ends.
                @SuppressWarnings("unchecked")
                List<UUID> notes = em.createNativeQuery(
                                "SELECT id FROM billing.documents WHERE referenced_document_id IN (:ids)", UUID.class)
                        .setParameter("ids", expired)
                        .getResultList();
                List<UUID> ids = new ArrayList<>(expired);
                notes.stream().filter(note -> !expired.contains(note)).forEach(ids::add);
                @SuppressWarnings("unchecked")
                List<String> artifactKeys = em.createNativeQuery(
                                "SELECT s3_key FROM billing.document_artifacts WHERE document_id IN (:ids)",
                                String.class)
                        .setParameter("ids", ids)
                        .getResultList();
                keys.addAll(artifactKeys);
                for (String statement : SANDBOX_DOCUMENT_ROWS) {
                    em.createNativeQuery(statement).setParameter("ids", ids).executeUpdate();
                }
                return ids.size();
            });
            for (int from = 0; from < keys.size(); from += S3_DELETE_MAX) {
                List<String> chunk = keys.subList(from, Math.min(keys.size(), from + S3_DELETE_MAX));
                try {
                    storage.delete(chunk);
                } catch (RuntimeException e) {
                    LOG.warnf(e, "Could not delete %d files of expired sandbox documents", chunk.size());
                }
            }
            total += batch;
        } while (batch > 0);
        return total;
    }

    /**
     * Unlike the sandbox documents, the files go first and the rows only once S3 confirms: no bucket rule
     * expires support/, so a row is the only record of a file to retry. A batch fits one S3 delete (1,000
     * keys). When S3 fails, the batch rolls back and the run stops; the next one tries those rows again.
     */
    private long deleteUnsentAttachments(OffsetDateTime before) {
        int limit = Math.min(batchSize, S3_DELETE_MAX);
        long total = 0;
        int batch;
        do {
            try {
                batch = QuarkusTransaction.requiringNew().call(() -> {
                    @SuppressWarnings("unchecked")
                    List<Object[]> rows = em.createNativeQuery("""
                                    SELECT id, storage_key FROM billing.support_attachments
                                    WHERE ticket_id IS NULL AND created_at < :before
                                    LIMIT :limit
                                    FOR UPDATE SKIP LOCKED
                                    """)
                            .setParameter("before", before)
                            .setParameter("limit", limit)
                            .getResultList();
                    if (rows.isEmpty()) {
                        return 0;
                    }
                    storage.delete(rows.stream().map(row -> (String) row[1]).toList());
                    em.createNativeQuery("DELETE FROM billing.support_attachments WHERE id IN (:ids)")
                            .setParameter(
                                    "ids",
                                    rows.stream().map(row -> (UUID) row[0]).toList())
                            .executeUpdate();
                    return rows.size();
                });
            } catch (RuntimeException e) {
                LOG.warnf(e, "Could not delete the files of unsent support attachments; the next run retries");
                return total;
            }
            total += batch;
        } while (batch > 0);
        return total;
    }

    /**
     * An export still in progress long after it was asked for lost its job (only the job's end moves it on), and
     * it would keep the account from asking for another. It fails, and goes like any other failed one later.
     */
    private void failStuckExports(OffsetDateTime before) {
        @SuppressWarnings("unchecked")
        List<UUID> stuck = QuarkusTransaction.requiringNew()
                .call(() -> em.createNativeQuery(STUCK_EXPORTS, UUID.class)
                        .setParameter("before", before)
                        .getResultList());
        // As the job's end would: its requester is told, and what an attempt uploaded goes.
        stuck.forEach(id -> exportHandler.fail(id, "Stuck in progress"));
        if (!stuck.isEmpty()) {
            LOG.warnf("Data retention failed %d document exports stuck in progress", stuck.size());
        }
    }

    /**
     * Exports whose files expired, and failed ones as old. Like the support attachments, the files go first and the
     * rows only once S3 confirms; an export has up to two files, so a batch of half the S3 limit fits one delete.
     */
    private long deleteExpiredExports(OffsetDateTime before) {
        int limit = Math.min(batchSize, S3_DELETE_MAX / 2);
        long total = 0;
        int batch;
        do {
            try {
                batch = QuarkusTransaction.requiringNew().call(() -> {
                    @SuppressWarnings("unchecked")
                    List<Object[]> rows = em.createNativeQuery(EXPIRED_EXPORTS)
                            .setParameter("before", before)
                            .setParameter("limit", limit)
                            .getResultList();
                    if (rows.isEmpty()) {
                        return 0;
                    }
                    // Also the keys an attempt may have uploaded without recording them.
                    storage.delete(rows.stream()
                            .flatMap(row -> Stream.concat(
                                    Stream.of((String) row[1], (String) row[2]),
                                    BuildDocumentExportHandler.fileKeys(
                                            (UUID) row[3],
                                            (UUID) row[0],
                                            LocalDate.parse((String) row[4]),
                                            LocalDate.parse((String) row[5]))
                                            .stream()))
                            .filter(Objects::nonNull)
                            .distinct()
                            .toList());
                    em.createNativeQuery("DELETE FROM billing.document_exports WHERE id IN (:ids)")
                            .setParameter(
                                    "ids",
                                    rows.stream().map(row -> (UUID) row[0]).toList())
                            .executeUpdate();
                    return rows.size();
                });
            } catch (RuntimeException e) {
                LOG.warnf(e, "Could not delete the files of expired document exports; the next run retries");
                return total;
            }
            total += batch;
        } while (batch > 0);
        return total;
    }

    private long deleteInBatches(String table, String condition, OffsetDateTime before) {
        // ctid: the row's physical address, so each batch deletes exactly the rows its subquery found.
        String sql = "DELETE FROM billing." + table + " WHERE ctid IN (SELECT ctid FROM billing." + table + " WHERE "
                + condition + " LIMIT :limit)";
        long total = 0;
        int batch;
        do {
            batch = QuarkusTransaction.requiringNew()
                    .call(() -> em.createNativeQuery(sql)
                            .setParameter("before", before)
                            .setParameter("limit", batchSize)
                            .executeUpdate());
            total += batch;
        } while (batch == batchSize);
        return total;
    }
}
