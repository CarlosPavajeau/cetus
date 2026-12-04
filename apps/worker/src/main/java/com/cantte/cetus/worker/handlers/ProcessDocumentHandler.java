package com.cantte.cetus.worker.handlers;

import com.cantte.cetus.dian.DianFaultException;
import com.cantte.cetus.dian.DianGateway;
import com.cantte.cetus.dian.DianResponse;
import com.cantte.cetus.dian.DianTransportException;
import com.cantte.cetus.dian.DianZip;
import com.cantte.cetus.dian.UploadResponse;
import com.cantte.cetus.domain.dian.DianFileNames;
import com.cantte.cetus.domain.dian.DianTime;
import com.cantte.cetus.domain.model.DocumentType;
import com.cantte.cetus.domain.model.Environment;
import com.cantte.cetus.jobs.JobTypes;
import com.cantte.cetus.persistence.FileSequence;
import com.cantte.cetus.persistence.entity.DianSubmissionEntity.ErrorKind;
import com.cantte.cetus.persistence.entity.DianSubmissionEntity.LastSend;
import com.cantte.cetus.persistence.entity.DocumentArtifactEntity.Kind;
import com.cantte.cetus.persistence.entity.JobEntity;
import com.cantte.cetus.signing.KeyMaterial;
import com.cantte.cetus.signing.XadesSigner;
import com.cantte.cetus.signing.XmlSupport;
import com.cantte.cetus.ubl.UblMarshaller;
import com.cantte.cetus.worker.builders.BuiltDocument;
import com.cantte.cetus.worker.builders.DocumentBuilder;
import com.cantte.cetus.worker.builders.DocumentSecrets;
import com.cantte.cetus.worker.runner.GiveUp;
import com.cantte.cetus.worker.runner.JobContext;
import com.cantte.cetus.worker.runner.JobHandler;
import com.cantte.cetus.worker.support.ArtifactStore;
import com.cantte.cetus.worker.support.ContextLoader;
import com.cantte.cetus.worker.support.CredentialCache;
import com.cantte.cetus.worker.support.DianClients;
import com.cantte.cetus.worker.support.KeyMaterialCache;
import com.cantte.cetus.worker.support.ProcessingContext;
import com.cantte.cetus.worker.support.ProviderSettings;
import com.cantte.cetus.worker.support.ResultRecorder;
import com.cantte.cetus.worker.support.SandboxCredentials;
import com.cantte.cetus.worker.support.Spans;
import io.micrometer.core.instrument.MeterRegistry;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.Tracer;
import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.jboss.logging.Logger;
import org.w3c.dom.Document;

/**
 * Full pipeline for one document: CUFE/CUDE → UBL → XAdES signature → zip → DIAN → result. Only the
 * first two steps depend on the document type; each type has its {@link DocumentBuilder}.
 *
 * <p>Idempotency towards the DIAN: if the previous attempt got no answer (timeout, I/O error, HTTP
 * error or SOAP fault), the document may already be registered, so the status is queried with the
 * CUFE or CUDE before sending again.
 */
@ApplicationScoped
public class ProcessDocumentHandler implements JobHandler {

    private static final Logger LOG = Logger.getLogger(ProcessDocumentHandler.class);

    @Inject
    Clock clock;

    @Inject
    MeterRegistry meters;

    @Inject
    ContextLoader loader;

    @Inject
    ResultRecorder recorder;

    @Inject
    ArtifactStore artifacts;

    @Inject
    KeyMaterialCache keyCache;

    @Inject
    DianClients dianClients;

    @Inject
    CredentialCache credentials;

    @Inject
    FileSequence fileSequence;

    @Inject
    ProviderSettings provider;

    @Inject
    SandboxCredentials sandbox;

    @Inject
    Instance<DocumentBuilder> builderInstances;

    @Inject
    Tracer tracer;

    @Inject
    JobContext jobContext;

    private Map<DocumentType, DocumentBuilder> builders;

    @PostConstruct
    void init() {
        builders = builderInstances.stream().collect(Collectors.toMap(DocumentBuilder::type, Function.identity()));
    }

    @Override
    public String type() {
        return JobTypes.PROCESS_DOCUMENT;
    }

    @Override
    public void handle(JobEntity job) {
        Optional<ProcessingContext> loaded = loader.startProcessing(job.referenceId);
        if (loaded.isEmpty()) {
            return;
        }
        ProcessingContext ctx = loaded.get();
        Span.current()
                .setAttribute("cetus.document.id", ctx.documentId().toString())
                .setAttribute("document.type", ctx.documentType().name())
                .setAttribute("environment", ctx.environment().name());
        DocumentBuilder builder = builders.get(ctx.documentType());
        if (builder == null) {
            recorder.gaveUp(ctx.documentId(), "Document type not supported yet: " + ctx.documentType());
            return;
        }

        KeyMaterial keys = keyCache.get(ctx.certificate());
        DianGateway dian = dianClients.forEnvironment(ctx.environment());
        boolean testSet = ctx.environment() == Environment.TEST && ctx.testSetId() != null;

        jobContext.ensureOwned();
        boolean mayBeRegistered = ctx.lastSend() == LastSend.UNANSWERED || ctx.lastSend() == LastSend.PROCESSED_BEFORE;
        if (!testSet && mayBeRegistered && ctx.existingCufe() != null) {
            if (registered(ctx, dian, keys, ctx.existingCufe())) {
                return;
            }
            // Its CUFE is the only way to recover that verdict: neither redate nor send again.
            if (ctx.lastSend() == LastSend.PROCESSED_BEFORE) {
                throw new IllegalStateException(
                        "The DIAN processed the document before but GetStatus has no verdict yet");
            }
        }

        // One instant for the day check, the issue date and SigningTime, so signing cannot cross midnight.
        Instant signedAt = clock.instant().truncatedTo(ChronoUnit.SECONDS);
        LocalDateTime now = LocalDateTime.ofInstant(signedAt, DianTime.ZONE);
        if (now.toLocalDate().equals(ctx.issueDate())) {
            send(ctx, builder, keys, dian, testSet, signedAt);
        } else {
            redated(ctx, now).ifPresent(redated -> send(redated, builder, keys, dian, testSet, signedAt));
        }
    }

    /**
     * The DIAN rejects a document whose issue date is not the day of its signature (FAD09e), and the signature
     * carries the time it was made: a document signed after the day it was created takes the day of its
     * signature. Empty when it cannot be sent.
     */
    private Optional<ProcessingContext> redated(ProcessingContext ctx, LocalDateTime now) {
        LocalDate endDate = ctx.authorization().endDate();
        if (endDate != null && now.toLocalDate().isAfter(endDate)) {
            recorder.resolutionExpired(ctx.documentId());
            return Optional.empty();
        }
        if (!recorder.redated(ctx.documentId(), now.toLocalDate(), now.toLocalTime())) {
            return Optional.empty();
        }
        LOG.infof("Document %s redated from %s to %s", ctx.documentId(), ctx.issueDate(), now.toLocalDate());
        Span.current().setAttribute("cetus.document.redated", true);
        meters.counter(
                        "cetus.documents.redated",
                        "document.type",
                        ctx.documentType().name(),
                        "environment",
                        ctx.environment().name())
                .increment();
        return Optional.of(loader.load(ctx.documentId())
                .orElseThrow(
                        () -> new IllegalStateException("Document " + ctx.documentId() + " vanished while redated")));
    }

    private void send(
            ProcessingContext ctx,
            DocumentBuilder builder,
            KeyMaterial keys,
            DianGateway dian,
            boolean testSet,
            Instant signedAt) {
        BuiltDocument built = Spans.traced(tracer, "document.build", () -> builder.build(ctx, secrets(ctx)));
        recorder.cufe(ctx.documentId(), built.uniqueCode());

        byte[] signedXml = Spans.traced(tracer, "document.sign", () -> sign(built.unsigned(), keys, signedAt));
        jobContext.ensureOwned();
        long sequence = fileSequence.next(ctx.issuerId(), ctx.issueDate().getYear());
        String nit = ctx.supplier().identificationNumber();
        String xmlName = DianFileNames.xml(
                ctx.documentType(), nit, provider.fileCode(), ctx.issueDate().getYear(), sequence);
        String zipName =
                DianFileNames.zip(nit, provider.fileCode(), ctx.issueDate().getYear(), sequence);
        byte[] zip = DianZip.single(xmlName, signedXml);

        artifacts.save(ctx, Kind.SIGNED_XML, xmlName, signedXml, "application/xml");
        artifacts.save(ctx, Kind.ZIP, zipName, zip, "application/zip");

        if (testSet) {
            sendTestSet(ctx, dian, keys, zipName, zip);
        } else {
            sendSync(ctx, dian, keys, zipName, zip, built.uniqueCode());
        }
    }

    @Override
    public void onDead(JobEntity job, String reason) {
        recorder.gaveUp(job.referenceId, "Gave up after " + job.attempts + " attempts: " + reason);
    }

    private DocumentSecrets secrets(ProcessingContext ctx) {
        if (ctx.environment() == Environment.SANDBOX) {
            return sandbox.secrets(ctx.issuerId());
        }
        String pin = credentials.open(ctx.pinSealed());
        // Retried until the range verification brings the DIAN's key: without it the CUFE would be invalid.
        if (ctx.documentType() == DocumentType.INVOICE
                && ctx.environment() == Environment.LIVE
                && ctx.technicalKeySealed() == null) {
            throw new IllegalStateException("The numbering range is still waiting for its technical key from the DIAN");
        }
        String technicalKey = ctx.technicalKeySealed() == null ? "" : credentials.open(ctx.technicalKeySealed());
        return new DocumentSecrets(pin, technicalKey);
    }

    private static byte[] sign(Document document, KeyMaterial keys, Instant signedAt) {
        new XadesSigner(Clock.fixed(signedAt, ZoneOffset.UTC))
                .sign(document, UblMarshaller.signatureSlot(document), keys, XadesSigner.SignerRole.SUPPLIER);
        return XmlSupport.serialize(document);
    }

    private void sendSync(
            ProcessingContext ctx, DianGateway dian, KeyMaterial keys, String zipName, byte[] zip, String cufe) {
        long start = System.currentTimeMillis();
        DianResponse response;
        try {
            response = dian.sendBillSync(zipName, zip, keys);
        } catch (DianTransportException e) {
            recorder.unanswered(
                    ctx.documentId(),
                    "SendBillSync",
                    transportErrorKind(e),
                    e.getMessage(),
                    System.currentTimeMillis() - start);
            throw e;
        } catch (DianFaultException e) {
            recordFault(ctx, "SendBillSync", e, start);
            throw escalate(e);
        }
        recorder.submission(
                ctx.documentId(),
                "SendBillSync",
                null,
                false,
                response,
                response.errors(),
                System.currentTimeMillis() - start);
        if (response.processedBefore()) {
            // An earlier send, by a run that lost the job while waiting for the DIAN, registered the document: the
            // verdict is that send's, not this refusal.
            if (registered(ctx, dian, keys, cufe)) {
                return;
            }
            throw new IllegalStateException("The DIAN processed the document before but GetStatus has no verdict yet");
        }
        storeResponse(ctx, response);
        recorder.completed(ctx.documentId(), response);
        LOG.infof(
                "Document %s %s by DIAN (%s)",
                ctx.fullNumber(), response.valid() ? "accepted" : "rejected", response.statusCode());
    }

    private void sendTestSet(ProcessingContext ctx, DianGateway dian, KeyMaterial keys, String zipName, byte[] zip) {
        long start = System.currentTimeMillis();
        UploadResponse upload;
        try {
            upload = dian.sendTestSetAsync(zipName, zip, ctx.testSetId(), keys);
        } catch (DianTransportException e) {
            recorder.unanswered(
                    ctx.documentId(),
                    "SendTestSetAsync",
                    transportErrorKind(e),
                    e.getMessage(),
                    System.currentTimeMillis() - start);
            throw e;
        } catch (DianFaultException e) {
            recordFault(ctx, "SendTestSetAsync", e, start);
            throw escalate(e);
        }
        recorder.submission(
                ctx.documentId(),
                "SendTestSetAsync",
                upload.zipKey(),
                false,
                null,
                upload.errors(),
                System.currentTimeMillis() - start);
        if (upload.zipKey() == null) {
            recorder.gaveUp(ctx.documentId(), "DIAN did not return a ZipKey: " + String.join("; ", upload.errors()));
            return;
        }
        recorder.submitted(ctx.documentId(), upload.zipKey(), ctx.testSetId());
    }

    /** Records the DIAN's verdict on the document with this CUFE, if it has an accepted one. */
    private boolean registered(ProcessingContext ctx, DianGateway dian, KeyMaterial keys, String cufe) {
        DianResponse status = dian.getStatus(cufe, keys);
        recorder.submission(ctx.documentId(), "GetStatus", cufe, false, status, status.errors(), 0);
        if (status.valid()) {
            storeResponse(ctx, status);
            recorder.completed(ctx.documentId(), status);
            return true;
        }
        return false;
    }

    private void storeResponse(ProcessingContext ctx, DianResponse response) {
        artifacts.save(
                ctx,
                Kind.DIAN_RESPONSE,
                "dian-response.xml",
                response.rawXml().getBytes(StandardCharsets.UTF_8),
                "application/xml");
        if (response.applicationResponse() != null) {
            artifacts.save(
                    ctx,
                    Kind.APPLICATION_RESPONSE,
                    "application-response.xml",
                    Base64.getDecoder().decode(response.applicationResponse()),
                    "application/xml");
        }
    }

    private void recordFault(ProcessingContext ctx, String operation, DianFaultException e, long start) {
        recorder.unanswered(
                ctx.documentId(),
                operation,
                e.retryable() ? ErrorKind.FAULT : null,
                e.getMessage(),
                System.currentTimeMillis() - start);
        artifacts.save(
                ctx,
                Kind.DIAN_RESPONSE,
                "dian-fault-" + System.currentTimeMillis() + ".xml",
                e.rawXml().getBytes(StandardCharsets.UTF_8),
                "application/xml");
        recorder.attemptFailed(ctx.documentId(), "DIAN fault: " + e.getMessage());
    }

    private static ErrorKind transportErrorKind(DianTransportException e) {
        return e.isTimeout() ? ErrorKind.TIMEOUT : ErrorKind.TRANSPORT;
    }

    /** A client fault repeats on every attempt and burns a file sequence each time, so stop retrying. */
    static RuntimeException escalate(DianFaultException e) {
        return e.retryable() ? e : new GiveUp("DIAN fault: " + e.getMessage(), e);
    }
}
