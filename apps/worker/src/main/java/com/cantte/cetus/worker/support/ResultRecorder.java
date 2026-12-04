package com.cantte.cetus.worker.support;

import com.cantte.cetus.aws.DocumentStorage;
import com.cantte.cetus.credits.CreditLedger;
import com.cantte.cetus.credits.Entitlements;
import com.cantte.cetus.dian.DianResponse;
import com.cantte.cetus.domain.Ids;
import com.cantte.cetus.domain.billing.CreditAlerts;
import com.cantte.cetus.domain.billing.OverageAlerts;
import com.cantte.cetus.domain.model.DocumentStatus;
import com.cantte.cetus.domain.model.DocumentType;
import com.cantte.cetus.domain.model.Environment;
import com.cantte.cetus.domain.usage.UsagePeriod;
import com.cantte.cetus.jobs.JobQueue;
import com.cantte.cetus.jobs.JobTypes;
import com.cantte.cetus.notifications.NotificationKind;
import com.cantte.cetus.notifications.Notifications;
import com.cantte.cetus.persistence.AfterCommit;
import com.cantte.cetus.persistence.audit.Actor;
import com.cantte.cetus.persistence.audit.AuditAction;
import com.cantte.cetus.persistence.audit.AuditLog;
import com.cantte.cetus.persistence.dian.DocumentDianRules;
import com.cantte.cetus.persistence.entity.CreditReservationEntity;
import com.cantte.cetus.persistence.entity.DianSubmissionEntity;
import com.cantte.cetus.persistence.entity.DocumentArtifactEntity;
import com.cantte.cetus.persistence.entity.DocumentEntity;
import com.cantte.cetus.persistence.entity.PlanEntity;
import com.cantte.cetus.persistence.entity.PlanVersionEntity;
import com.cantte.cetus.persistence.entity.SoftwareCredentialEntity;
import com.cantte.cetus.persistence.entity.SubscriptionEntity;
import com.cantte.cetus.persistence.usage.UsageCounters;
import com.cantte.cetus.webhooks.WebhookEventType;
import com.cantte.cetus.webhooks.WebhookEventType.Outcome;
import com.cantte.cetus.webhooks.WebhookPublisher;
import com.cantte.cetus.worker.batches.BatchClosure;
import com.cantte.cetus.worker.notifications.Numbers;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jboss.logging.Logger;

/** Short transactions that persist the outcome of each step. */
@ApplicationScoped
public class ResultRecorder {

    private static final Logger LOG = Logger.getLogger(ResultRecorder.class);

    static final String RESOLUTION_EXPIRED = "La resolución de numeración venció antes de firmar el documento";

    /** From creation to the DIAN's verdict: seconds usually, much longer while the DIAN is down. */
    private static final Duration[] VALIDATION_BUCKETS = {
        Duration.ofSeconds(1),
        Duration.ofSeconds(5),
        Duration.ofSeconds(10),
        Duration.ofSeconds(30),
        Duration.ofMinutes(1),
        Duration.ofMinutes(5),
        Duration.ofMinutes(30)
    };

    @Inject
    JobQueue jobs;

    @Inject
    MeterRegistry meters;

    @Inject
    AfterCommit afterCommit;

    @Inject
    WebhookPublisher webhooks;

    @Inject
    UsageCounters usage;

    @Inject
    DocumentDianRules dianRules;

    @Inject
    Notifications notifications;

    @Inject
    CreditLedger credits;

    @Inject
    AuditLog auditLog;

    @Inject
    BatchClosure batches;

    @Transactional(Transactional.TxType.REQUIRES_NEW)
    public void artifact(UUID documentId, DocumentArtifactEntity.Kind kind, DocumentStorage.StoredObject stored) {
        DocumentArtifactEntity artifact = new DocumentArtifactEntity();
        artifact.id = Ids.newId();
        artifact.documentId = documentId;
        artifact.kind = kind;
        artifact.s3Key = stored.key();
        artifact.sha256 = stored.sha256();
        artifact.sizeBytes = stored.size();
        artifact.contentType = stored.contentType();
        artifact.persist();
    }

    @Transactional(Transactional.TxType.REQUIRES_NEW)
    public void submission(
            UUID documentId,
            String operation,
            String trackId,
            boolean timedOut,
            DianResponse response,
            List<String> errors,
            long durationMs) {
        DianSubmissionEntity submission = new DianSubmissionEntity();
        submission.id = Ids.newId();
        submission.documentId = documentId;
        submission.operation = operation;
        submission.trackId = trackId;
        submission.timedOut = timedOut;
        submission.durationMs = (int) durationMs;
        if (response != null) {
            submission.valid = response.valid();
            submission.statusCode = response.statusCode();
            submission.statusMessage = response.statusDescription();
        }
        submission.errors = new ArrayList<>(errors == null ? List.of() : errors);
        submission.persist();
    }

    /** A call the DIAN did not answer: a timeout, an I/O or HTTP error, or a SOAP fault. */
    @Transactional(Transactional.TxType.REQUIRES_NEW)
    public void unanswered(
            UUID documentId,
            String operation,
            DianSubmissionEntity.ErrorKind errorKind,
            String error,
            long durationMs) {
        DianSubmissionEntity submission = new DianSubmissionEntity();
        submission.id = Ids.newId();
        submission.documentId = documentId;
        submission.operation = operation;
        submission.timedOut = errorKind == DianSubmissionEntity.ErrorKind.TIMEOUT;
        submission.errorKind = errorKind;
        submission.durationMs = (int) durationMs;
        submission.errors = new ArrayList<>(List.of(error));
        submission.persist();
    }

    @Transactional(Transactional.TxType.REQUIRES_NEW)
    public void cufe(UUID documentId, String cufe) {
        DocumentEntity doc = DocumentEntity.lock(documentId);
        doc.cufe = cufe;
    }

    /** Async test set upload accepted by the DIAN: poll GetStatusZip later. */
    @Transactional(Transactional.TxType.REQUIRES_NEW)
    public void submitted(UUID documentId, String zipKey, String testSetId) {
        DocumentEntity doc = DocumentEntity.lock(documentId);
        if (doc.status.isFinal()) {
            return;
        }
        doc.status = DocumentStatus.SUBMITTED;
        doc.dianTrackId = zipKey;
        doc.dianTestSetId = testSetId;
        jobs.enqueue(JobTypes.CHECK_TEST_SET_STATUS, documentId, Duration.ofSeconds(10));
    }

    /**
     * The DIAN's verdict. Recorded once: a job whose lease expired can run again and get its own answer, and
     * the document must not be delivered, published or billed twice. See {@link DocumentEntity#lock}.
     *
     * <p>A verdict for a document Cetus gave up on is recorded too, since the DIAN holds the fiscal truth: the
     * integrator gets the verdict's event after the failed one, a credit support gave back is charged again, and
     * the change is audited for the Cetus team (alert DOCUMENT_LATE_VERDICT).
     */
    @Transactional(Transactional.TxType.REQUIRES_NEW)
    public void completed(UUID documentId, DianResponse response) {
        DocumentEntity doc = DocumentEntity.lock(documentId);
        if (doc.status.hasVerdict()) {
            return;
        }
        if (doc.status == DocumentStatus.FAILED) {
            LOG.warnf(
                    "Document %s %s by the DIAN after Cetus gave up on it",
                    documentId, response.valid() ? "accepted" : "rejected");
            auditLog.record(
                    doc.accountId,
                    Actor.system(),
                    null,
                    AuditAction.DOCUMENT_LATE_VERDICT,
                    "document",
                    doc.id,
                    Map.of(
                            "status",
                            response.valid() ? DocumentStatus.ACCEPTED.name() : DocumentStatus.REJECTED.name()));
        }
        doc.status = response.valid() ? DocumentStatus.ACCEPTED : DocumentStatus.REJECTED;
        doc.dianStatusCode = response.statusCode();
        doc.dianStatusMessage = response.statusDescription();
        doc.dianErrors = new ArrayList<>(response.errors());
        doc.validatedAt = OffsetDateTime.now();
        dianRules.record(documentId, response.errors());
        if (response.valid()) {
            // Same transaction as the status change: an accepted document is always delivered.
            jobs.enqueue(JobTypes.DELIVER_DOCUMENT, documentId);
            if (doc.environment == Environment.LIVE) {
                credits.confirm(documentId, doc.validatedAt);
                bill(doc);
            }
        } else if (doc.environment == Environment.LIVE) {
            credits.release(documentId, Actor.system(), "Rechazado por la DIAN");
        }
        webhooks.publish(
                WebhookEventType.forDocument(doc.documentType, response.valid() ? Outcome.ACCEPTED : Outcome.REJECTED),
                doc);
        finishedInBatch(doc);
        DocumentType type = doc.documentType;
        Environment environment = doc.environment;
        Duration toValidation = Duration.between(doc.createdAt, doc.validatedAt);
        afterCommit.run(() -> {
            finalized(type, environment, response.valid() ? "accepted" : "rejected");
            Timer.builder("cetus.documents.time_to_validation")
                    .tag("document.type", type.name())
                    .tag("environment", environment.name())
                    .serviceLevelObjectives(VALIDATION_BUCKETS)
                    .register(meters)
                    .record(toValidation);
        });
    }

    /** Last, after every other lock of the document's transaction (see {@link BatchClosure}). */
    private void finishedInBatch(DocumentEntity doc) {
        if (doc.batchId != null) {
            batches.documentFinished(doc.batchId);
        }
    }

    private void finalized(DocumentType type, Environment environment, String outcome) {
        meters.counter(
                        "cetus.documents.finalized",
                        "document.type",
                        type.name(),
                        "environment",
                        environment.name(),
                        "outcome",
                        outcome)
                .increment();
    }

    /**
     * Counts the document in its month, for the statistics, and tells the billing contact when the credits in force
     * reach a share of what they were granted with, when the document took the package's grace margin, or, for a
     * subscription, when the period's overage reaches a share of its limit. Each lot or period starts the notices
     * again; a document that reserved nothing, like Cetus' own invoices, tells nothing.
     */
    private void bill(DocumentEntity doc) {
        usage.record(doc.accountId, UsagePeriod.of(doc.validatedAt), doc.documentType);
        List<CreditReservationEntity> reservations = CreditReservationEntity.listByDocument(doc.id);
        if (reservations.isEmpty()) {
            return;
        }
        CreditLedger.Balance balance = credits.balance(doc.accountId, doc.validatedAt);
        Optional<Entitlements.Subscribed> subscription = balance.entitlement().subscription();
        if (subscription.isPresent()) {
            boolean overage = doc.documentType != DocumentType.CREDIT_NOTE
                    && reservations.stream()
                            .anyMatch(r -> r.kind == CreditReservationEntity.Kind.OVERAGE
                                    && r.status == CreditReservationEntity.Status.CONFIRMED
                                    && !r.settled);
            if (overage) {
                overageNotice(doc.accountId, subscription.get());
            }
            return;
        }
        if (balance.grantLastId() == null) {
            return;
        }
        boolean grace = doc.documentType != DocumentType.CREDIT_NOTE
                && reservations.stream()
                        .anyMatch(r -> r.kind == CreditReservationEntity.Kind.GRACE
                                && r.status == CreditReservationEntity.Status.CONFIRMED
                                && !r.settled);
        if (grace) {
            notifications.request(
                    doc.accountId,
                    NotificationKind.CREDITS_GRACE,
                    "credits_grace:%s:%s".formatted(doc.accountId, balance.grantLastId()),
                    Map.of(
                            "graceUsed", Numbers.count(balance.graceUsed()),
                            "graceMargin", Numbers.count(balance.entitlement().graceMargin())));
            return;
        }
        CreditAlerts.reached(balance.granted() - balance.available(), balance.granted())
                .ifPresent(percent -> notifications.request(
                        doc.accountId,
                        NotificationKind.CREDITS_USAGE,
                        "credits_usage:%s:%s:%d".formatted(doc.accountId, balance.grantLastId(), percent),
                        Map.of(
                                "percent", percent.toString(),
                                "available", Numbers.count(balance.available()),
                                "granted", Numbers.count(balance.granted()),
                                "graceMargin",
                                        Numbers.count(balance.entitlement().graceMargin()))));
    }

    private void overageNotice(UUID accountId, Entitlements.Subscribed subscription) {
        int used = credits.overageUsed(subscription.periodId(), false);
        OverageAlerts.reached(used, subscription.overageLimit()).ifPresent(percent -> {
            SubscriptionEntity current = SubscriptionEntity.findById(subscription.id());
            PlanVersionEntity version = PlanVersionEntity.findById(current.planVersionId);
            notifications.request(
                    accountId,
                    NotificationKind.SUBSCRIPTION_OVERAGE,
                    "subscription_overage:%s:%d".formatted(subscription.periodId(), percent),
                    Map.of(
                            "percent", percent.toString(),
                            "used", Numbers.count(used),
                            "limit", Numbers.count(subscription.overageLimit()),
                            "plan", PlanEntity.<PlanEntity>findById(version.planId).name));
        });
    }

    /**
     * The DIAN accepted the test set this document was sent with; the API stops taking test invoices for it. The
     * set is the document's, not the software's active one: the issuer may have replaced it since the upload.
     */
    @Transactional(Transactional.TxType.REQUIRES_NEW)
    public void testSetAccepted(UUID documentId) {
        DocumentEntity doc = DocumentEntity.findById(documentId);
        if (doc.dianTestSetId != null) {
            SoftwareCredentialEntity.markTestSetAccepted(doc.issuerId, doc.dianTestSetId);
        }
    }

    /**
     * A failed attempt the job retries: the document keeps processing, with the reason in its message. Integrators
     * are not told: {@link #gaveUp} does that once nothing will run again.
     */
    @Transactional(Transactional.TxType.REQUIRES_NEW)
    public void attemptFailed(UUID documentId, String message) {
        DocumentEntity doc = DocumentEntity.lock(documentId);
        if (!doc.status.isFinal()) {
            doc.dianStatusMessage = message;
        }
    }

    /**
     * The document takes the day and time of its signature. False when nothing will process it again: another
     * run finished it meanwhile.
     */
    @Transactional(Transactional.TxType.REQUIRES_NEW)
    public boolean redated(UUID documentId, LocalDate issueDate, LocalTime issueTime) {
        DocumentEntity doc = DocumentEntity.lock(documentId);
        if (doc.status.isFinal()) {
            return false;
        }
        doc.issueDate = issueDate;
        doc.issueTime = issueTime;
        return true;
    }

    /**
     * The numbering resolution expired before the document could be signed (FAD09a/b): it is FAILED and, unlike
     * {@link #gaveUp}, its credit goes back, since the DIAN has not accepted it. Either it was never sent, or GetStatus
     * just found no accepted document with its CUFE.
     */
    @Transactional(Transactional.TxType.REQUIRES_NEW)
    public void resolutionExpired(UUID documentId) {
        DocumentEntity doc = DocumentEntity.lock(documentId);
        if (doc.status.isFinal()) {
            return;
        }
        doc.status = DocumentStatus.FAILED;
        doc.dianStatusMessage = RESOLUTION_EXPIRED;
        if (doc.environment == Environment.LIVE) {
            credits.release(documentId, Actor.system(), RESOLUTION_EXPIRED);
        }
        webhooks.publish(WebhookEventType.forDocument(doc.documentType, Outcome.FAILED), doc);
        finishedInBatch(doc);
        DocumentType type = doc.documentType;
        Environment environment = doc.environment;
        afterCommit.run(() -> finalized(type, environment, "failed"));
    }

    /** No job will process the document again: it is FAILED, and the failed event is published. */
    @Transactional(Transactional.TxType.REQUIRES_NEW)
    public void gaveUp(UUID documentId, String message) {
        DocumentEntity doc = DocumentEntity.lock(documentId);
        if (doc.status.isFinal()) {
            return;
        }
        doc.status = DocumentStatus.FAILED;
        doc.dianStatusMessage = message;
        webhooks.publish(WebhookEventType.forDocument(doc.documentType, Outcome.FAILED), doc);
        finishedInBatch(doc);
        DocumentType type = doc.documentType;
        Environment environment = doc.environment;
        afterCommit.run(() -> finalized(type, environment, "failed"));
    }
}
