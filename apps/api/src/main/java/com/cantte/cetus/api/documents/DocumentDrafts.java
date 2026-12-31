package com.cantte.cetus.api.documents;

import com.cantte.cetus.api.error.ProblemDetail;
import com.cantte.cetus.cache.Cache;
import com.cantte.cetus.cache.Caches;
import com.cantte.cetus.credits.CreditLedger;
import com.cantte.cetus.domain.DomainException;
import com.cantte.cetus.domain.calc.CalculationResult;
import com.cantte.cetus.domain.dian.DianTime;
import com.cantte.cetus.domain.model.DocumentStatus;
import com.cantte.cetus.domain.model.DocumentType;
import com.cantte.cetus.domain.model.Environment;
import com.cantte.cetus.domain.model.SoftwarePurpose;
import com.cantte.cetus.jobs.JobQueue;
import com.cantte.cetus.jobs.JobTypes;
import com.cantte.cetus.persistence.AfterCommit;
import com.cantte.cetus.persistence.entity.DocumentBatchEntity;
import com.cantte.cetus.persistence.entity.DocumentEntity;
import com.cantte.cetus.persistence.entity.IssuerEntity;
import com.cantte.cetus.persistence.entity.SigningCertificateEntity;
import com.cantte.cetus.persistence.entity.SoftwareCredentialEntity;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.WebApplicationException;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

/**
 * The steps every document type shares at creation: the issuer can issue, the document takes the
 * next number of its own range, the calculation is stored as lines and taxes, and the job is enqueued.
 */
@ApplicationScoped
public class DocumentDrafts {

    private static final Logger LOG = Logger.getLogger(DocumentDrafts.class);

    @Inject
    JobQueue jobs;

    @Inject
    AfterCommit afterCommit;

    @Inject
    MeterRegistry meters;

    @Inject
    CreditLedger credits;

    @ConfigProperty(name = "cetus.sandbox.daily-documents")
    int sandboxDailyDocuments;

    private final Cache<String, Boolean> credentialed;

    @Inject
    public DocumentDrafts(
            Caches caches,
            @ConfigProperty(name = "cetus.cache.issuers.max-entries", defaultValue = "1024") int capacity) {
        credentialed = caches.shared("issuer-credentials", capacity, Duration.ofSeconds(30), Boolean.class);
    }

    /** Whether the issuer's status lets it issue in the environment: ENABLED, or TESTING with a test key. */
    public static boolean canIssue(IssuerEntity issuer, Environment environment) {
        return issuer.status == IssuerEntity.Status.ENABLED
                || (environment == Environment.TEST && issuer.status == IssuerEntity.Status.TESTING);
    }

    /** Refuses an issuer that cannot issue with the software of this purpose in the environment. */
    public void ensureReady(IssuerEntity issuer, Environment environment, SoftwarePurpose purpose) {
        if (!canIssue(issuer, environment)) {
            throw new DomainException("issuer_not_ready", "The issuer is not enabled to issue documents yet");
        }
        if (environment == Environment.SANDBOX) {
            // Signed with Cetus' sandbox credentials, never with the issuer's.
            return;
        }
        // Credentials are only ever replaced, never removed, so an issuer that had them keeps having them.
        Optional<Boolean> ready = credentialed.find(
                issuer.id + ":" + purpose,
                () -> missingCredential(issuer.id, purpose)
                        .map(missing -> Optional.<Boolean>empty())
                        .orElse(Optional.of(Boolean.TRUE)));
        if (ready.isEmpty()) {
            Optional<DomainException> missing = missingCredential(issuer.id, purpose);
            if (missing.isPresent()) {
                throw missing.get();
            }
        }
    }

    private static Optional<DomainException> missingCredential(UUID issuerId, SoftwarePurpose purpose) {
        if (SoftwareCredentialEntity.findActive(issuerId, purpose).isEmpty()) {
            return Optional.of(
                    switch (purpose) {
                        case INVOICING ->
                            new DomainException(
                                    "issuer_missing_software", "The issuer has no DIAN software credentials");
                        case POS ->
                            new DomainException(
                                    "issuer_missing_pos_software",
                                    "The issuer has no DIAN software credentials for the POS document");
                    });
        }
        // An accepted test set takes no more documents, but habilitación still validates them with
        // SendBillSync: the worker switches to it on its own once the set is accepted.
        if (SigningCertificateEntity.findActive(issuerId).isEmpty()) {
            return Optional.of(
                    new DomainException("issuer_missing_certificate", "The issuer has no signing certificate"));
        }
        return Optional.empty();
    }

    /**
     * The invoice the correction points at, locked until the transaction ends; it must belong to the
     * account and environment and be accepted by the DIAN.
     */
    public DocumentEntity lockCorrectedInvoice(
            UUID accountId, Environment environment, InvoiceCorrectionRequest request, String verb) {
        DocumentEntity invoice = lockCorrected(accountId, environment, DocumentType.INVOICE, request.invoiceId())
                .orElseThrow(() -> new NotFoundException("Invoice not found"));
        if (invoice.status != DocumentStatus.ACCEPTED) {
            throw new DomainException(
                    "invoice_not_accepted",
                    "Only invoices accepted by the DIAN can be " + verb + "; this one is " + invoice.status);
        }
        return invoice;
    }

    /** The ticket an adjustment note points at, under the rules of {@link #lockCorrectedInvoice}. */
    public DocumentEntity lockCorrectedTicket(UUID accountId, Environment environment, UUID ticketId) {
        DocumentEntity ticket = lockCorrected(accountId, environment, DocumentType.POS_TICKET, ticketId)
                .orElseThrow(() -> new NotFoundException("POS ticket not found"));
        if (ticket.status != DocumentStatus.ACCEPTED) {
            throw new DomainException(
                    "pos_ticket_not_accepted",
                    "Only POS tickets accepted by the DIAN can be adjusted; this one is " + ticket.status);
        }
        return ticket;
    }

    private static Optional<DocumentEntity> lockCorrected(
            UUID accountId, Environment environment, DocumentType type, UUID id) {
        return DocumentEntity.lockForAccount(accountId, id, environment).filter(doc -> doc.documentType == type);
    }

    /**
     * A new document of the type, dated now in Colombia time and numbered from the issuer's active range
     * for that type, with the calculated totals, lines and taxes. The caller fills in the rest and
     * calls {@link #submit}.
     */
    public DocumentEntity draft(
            UUID accountId,
            IssuerEntity issuer,
            Environment environment,
            DocumentType type,
            CalculationResult calculation) {
        ZonedDateTime now = ZonedDateTime.now(DianTime.ZONE).truncatedTo(ChronoUnit.SECONDS);
        if (environment == Environment.SANDBOX) {
            requireSandboxQuota(accountId, now, 1);
        }
        return DocumentEntity.draft(accountId, issuer, environment, type, calculation, now);
    }

    /**
     * Persists the document, reserves its credit when it is LIVE and enqueues its processing, in the caller's
     * transaction: a refused credit undoes the number too. A SANDBOX document waits one to three seconds
     * first, about what the DIAN takes, so an integration does not count on an answer faster than production
     * will give.
     */
    @Transactional(Transactional.TxType.MANDATORY)
    public void submit(DocumentEntity doc) {
        // Flush so the database-generated createdAt is in the response.
        doc.persistAndFlush();
        if (doc.environment == Environment.LIVE) {
            credits.reserve(doc.accountId, doc.id, doc.documentType, OffsetDateTime.now());
        }
        Duration delay = doc.environment == Environment.SANDBOX
                ? Duration.ofMillis(ThreadLocalRandom.current().nextLong(1000, 3001))
                : Duration.ZERO;
        jobs.enqueue(JobTypes.PROCESS_DOCUMENT, doc.id, delay);
        LOG.infof("Document %s received (%s, %s)", doc.id, doc.documentType, doc.environment);
        afterCommit.run(() -> meters.counter(
                        "cetus.documents.created",
                        "document.type",
                        doc.documentType.name(),
                        "environment",
                        doc.environment.name())
                .increment());
    }

    /** Links the note to the invoice or ticket it corrects, taking its currency, customer and payment, and submits it. */
    @Transactional(Transactional.TxType.MANDATORY)
    public void submitCorrection(
            DocumentEntity note, DocumentEntity corrected, CorrectionRequest request, String rawJson) {
        note.referencedDocumentId = corrected.id;
        note.correctionConcept = request.concept().name();
        note.correctionDescription = request.description();
        note.currency = corrected.currency;
        note.customer = corrected.customer;
        note.payment = corrected.payment;
        note.notes = request.notes() == null ? List.of() : List.copyOf(request.notes());
        note.requestPayload = rawJson;
        note.externalReference = request.externalReference();
        submit(note);
    }

    /** Refuses {@code count} more SANDBOX documents today if they do not fit in the account's daily quota. */
    @Transactional(Transactional.TxType.MANDATORY)
    public void requireSandboxQuota(UUID accountId, long count) {
        requireSandboxQuota(accountId, ZonedDateTime.now(DianTime.ZONE).truncatedTo(ChronoUnit.SECONDS), count);
    }

    /**
     * The sandbox is free, so an account issues at most {@code cetus.sandbox.daily-documents} a day there, counting
     * the items its open batches have yet to turn into documents. A lock per account until the transaction ends keeps
     * two requests, or a request and a batch block, from both counting one slot left.
     */
    private void requireSandboxQuota(UUID accountId, ZonedDateTime now, long count) {
        DocumentEntity.lockSandboxQuota(accountId);
        sandboxRefusal(accountId, now, count).ifPresent(refusal -> {
            throw refusal;
        });
    }

    /**
     * What {@link #draft} would refuse one more SANDBOX document with now, if anything. It takes no lock, so it only
     * informs: a document issued meanwhile can take the last slot.
     */
    @Transactional(Transactional.TxType.MANDATORY)
    public Optional<SandboxDailyLimit> sandboxRefusalNow(UUID accountId) {
        return sandboxRefusal(accountId, ZonedDateTime.now(DianTime.ZONE).truncatedTo(ChronoUnit.SECONDS), 1);
    }

    private Optional<SandboxDailyLimit> sandboxRefusal(UUID accountId, ZonedDateTime now, long count) {
        ZonedDateTime midnight = now.toLocalDate().atStartOfDay(DianTime.ZONE);
        long issuedToday = DocumentEntity.count(
                "accountId = ?1 and environment = ?2 and createdAt >= ?3",
                accountId,
                Environment.SANDBOX,
                midnight.toOffsetDateTime());
        long pending = DocumentBatchEntity.pendingItems(accountId, Environment.SANDBOX, null);
        if (issuedToday + pending + count <= sandboxDailyDocuments) {
            return Optional.empty();
        }
        return Optional.of(new SandboxDailyLimit(sandboxDailyDocuments, Duration.between(now, midnight.plusDays(1))));
    }

    /** 429 until midnight in Colombia, when the account's sandbox quota starts again. */
    public static class SandboxDailyLimit extends WebApplicationException {

        public static final String CODE = "sandbox_daily_limit";

        SandboxDailyLimit(int limit, Duration untilMidnight) {
            this("This account already issued its " + limit + " sandbox documents of the day", untilMidnight);
        }

        private SandboxDailyLimit(String detail, Duration untilMidnight) {
            super(
                    detail,
                    ProblemDetail.builder(429, CODE, detail)
                            .header("Retry-After", Math.max(1, untilMidnight.toSeconds()))
                            .build());
        }
    }
}
