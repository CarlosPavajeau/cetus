package com.cantte.cetus.worker.exports;

import com.cantte.cetus.aws.DocumentStorage;
import com.cantte.cetus.domain.model.DocumentStatus;
import com.cantte.cetus.jobs.JobTypes;
import com.cantte.cetus.notifications.NotificationKind;
import com.cantte.cetus.notifications.Notifications;
import com.cantte.cetus.persistence.entity.DocumentArtifactEntity;
import com.cantte.cetus.persistence.entity.DocumentArtifactEntity.Kind;
import com.cantte.cetus.persistence.entity.DocumentEntity;
import com.cantte.cetus.persistence.entity.DocumentExportEntity;
import com.cantte.cetus.persistence.entity.IssuerEntity;
import com.cantte.cetus.persistence.entity.JobEntity;
import com.cantte.cetus.worker.exports.DocumentExportCsv.Issuer;
import com.cantte.cetus.worker.notifications.Dates;
import com.cantte.cetus.worker.runner.JobContext;
import com.cantte.cetus.worker.runner.JobHandler;
import com.cantte.cetus.worker.runner.RetryLater;
import io.quarkus.narayana.jta.QuarkusTransaction;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

/**
 * Builds the files of a document export: the CSV and, if asked, a ZIP with each document's AttachedDocument and PDF
 * under a folder named by its number. Both are written to disk a page of documents at a time and uploaded from
 * there, so a year of documents never sits in memory. Then the export is READY and its requester gets an email.
 */
@ApplicationScoped
public class BuildDocumentExportHandler implements JobHandler {

    private static final FileAttribute<Set<PosixFilePermission>> OWNER_ONLY =
            PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------"));

    private static final Duration DELIVERY_WAIT = Duration.ofMinutes(1);

    private static final Logger LOG = Logger.getLogger(BuildDocumentExportHandler.class);

    @Inject
    DocumentStorage storage;

    @Inject
    Notifications notifications;

    @Inject
    JobContext jobContext;

    @ConfigProperty(name = "cetus.exports.retention")
    Duration retention;

    /** Documents read per transaction. */
    @ConfigProperty(name = "cetus.exports.page-size", defaultValue = "200")
    int pageSize;

    /** What a page of documents puts in the files, read in one transaction. */
    private record Page(List<Line> lines, UUID last) {}

    private record Line(DocumentEntity doc, Issuer issuer, String referenced, List<String> fileKeys) {}

    @Override
    public String type() {
        return JobTypes.BUILD_DOCUMENT_EXPORT;
    }

    @Override
    public void handle(JobEntity job) throws IOException {
        DocumentExportEntity export = QuarkusTransaction.requiringNew()
                .call(() -> DocumentExportEntity.<DocumentExportEntity>findByIdOptional(job.referenceId)
                        .filter(found -> found.status == DocumentExportEntity.Status.PENDING)
                        .orElse(null));
        if (export == null) {
            return;
        }
        // Only this process may read them: the files hold the account's documents.
        Path dir = Files.createTempDirectory("cetus-export-", OWNER_ONLY);
        try {
            build(export, dir);
        } finally {
            try (Stream<Path> files = Files.list(dir)) {
                for (Path file : files.toList()) {
                    Files.deleteIfExists(file);
                }
            }
            Files.deleteIfExists(dir);
        }
    }

    private void build(DocumentExportEntity export, Path dir) throws IOException {
        Path csv = dir.resolve("documentos.csv");
        Path zip = dir.resolve("documentos.zip");
        Map<UUID, Issuer> issuers = new HashMap<>();
        Set<String> folders = new HashSet<>();
        int count = 0;
        try (Writer writer =
                        new BufferedWriter(new OutputStreamWriter(Files.newOutputStream(csv), StandardCharsets.UTF_8));
                ZipOutputStream files = export.includeFiles ? new ZipOutputStream(Files.newOutputStream(zip)) : null) {
            DocumentExportCsv.start(writer);
            // Leaves out the documents created after the export was asked for, so it holds what the API counted
            // against the limit.
            UUID before = createdUpTo(export.id);
            while (true) {
                jobContext.ensureOwned();
                UUID after = before;
                Page page = QuarkusTransaction.requiringNew().call(() -> page(export, after, pageSize, issuers));
                for (Line line : page.lines()) {
                    DocumentExportCsv.line(writer, line.doc(), line.issuer(), line.referenced());
                    if (files != null) {
                        add(files, line, folders);
                    }
                }
                count += page.lines().size();
                if (page.last() == null) {
                    break;
                }
                before = page.last();
            }
        }
        String base = base(export);
        String csvKey = base + ".csv";
        // A run whose lease went to another attempt stops before it overwrites that attempt's files.
        jobContext.ensureOwned();
        storage.putFile(csvKey, csv, "text/csv; charset=utf-8");
        String zipKey = null;
        if (export.includeFiles) {
            zipKey = base + ".zip";
            storage.putFile(zipKey, zip, "application/zip");
        }
        int documents = count;
        String zipStored = zipKey;
        DocumentExportEntity.Status status = QuarkusTransaction.requiringNew()
                .call(() -> DocumentExportEntity.lock(export.id)
                        .map(locked -> {
                            if (locked.status == DocumentExportEntity.Status.PENDING) {
                                locked.ready(documents, csvKey, zipStored, retention);
                                notice(locked);
                            }
                            return locked.status;
                        })
                        .orElse(DocumentExportEntity.Status.FAILED));
        if (status != DocumentExportEntity.Status.READY) {
            // Data retention failed the export meanwhile, so no row will ever point at these files. When another
            // attempt recorded it READY instead, the files under these keys are that attempt's: they stay.
            deleteFiles(export);
            return;
        }
        LOG.infof("Export %s built with %d documents", export.id, documents);
    }

    /**
     * Above every id created in the same millisecond as {@code id}, and below every later one: UUID v7 ids are ordered
     * by their millisecond only, with random bits after it.
     */
    static UUID createdUpTo(UUID id) {
        long millis = id.getMostSignificantBits() >>> 16;
        return new UUID((millis + 1) << 16, 0);
    }

    /** Where its files go, without the extension; the same on every attempt, so a failed one can be cleaned. */
    static String base(DocumentExportEntity export) {
        return base(export.accountId, export.id, export.issuedFrom, export.issuedTo);
    }

    /** As {@link #base(DocumentExportEntity)}, from the export's columns. */
    public static String base(UUID accountId, UUID id, LocalDate from, LocalDate to) {
        return "exports/%s/%s/%s".formatted(accountId, id, fileName(from, to));
    }

    /** The CSV and the ZIP an attempt may have uploaded, whether or not the export recorded them. */
    public static List<String> fileKeys(UUID accountId, UUID id, LocalDate from, LocalDate to) {
        String base = base(accountId, id, from, to);
        return List.of(base + ".csv", base + ".zip");
    }

    /**
     * Files an attempt may have uploaded before it failed; deleting a missing key is not an error in S3. If it fails,
     * data retention deletes them with the export's row.
     */
    private void deleteFiles(DocumentExportEntity export) {
        try {
            storage.delete(fileKeys(export.accountId, export.id, export.issuedFrom, export.issuedTo));
        } catch (RuntimeException e) {
            LOG.warnf(e, "Could not delete the files of export %s", export.id);
        }
    }

    /** "documentos-2026-01-01-a-2026-03-31": the name the browser saves the files with. */
    public static String fileName(DocumentExportEntity export) {
        return fileName(export.issuedFrom, export.issuedTo);
    }

    private static String fileName(LocalDate from, LocalDate to) {
        return "documentos-%s-a-%s".formatted(from, to);
    }

    /** Newest first, as {@link DocumentEntity#pageForAccount} goes; {@code last} is null on the last page. */
    private static Page page(DocumentExportEntity export, UUID before, int size, Map<UUID, Issuer> issuers) {
        List<DocumentEntity> docs = DocumentEntity.pageForAccount(export.accountId, export.search(), before, size + 1);
        List<DocumentEntity> page = docs.subList(0, Math.min(size, docs.size()));
        Map<UUID, String> referenced = referencedNumbers(export.accountId, page);
        if (export.includeFiles) {
            awaitDelivery(page);
        }
        List<Line> lines = new ArrayList<>(page.size());
        for (DocumentEntity doc : page) {
            Issuer issuer = issuers.computeIfAbsent(
                    doc.issuerId,
                    id -> IssuerEntity.findForAccount(export.accountId, id)
                            .map(found -> new Issuer(found.nit, found.legalName))
                            .orElse(new Issuer("", "")));
            List<String> keys = export.includeFiles ? fileKeys(doc.id) : List.of();
            String invoice = doc.referencedDocumentId == null ? null : referenced.get(doc.referencedDocumentId);
            lines.add(new Line(doc, issuer, invoice, keys));
        }
        return new Page(lines, docs.size() > size ? page.getLast().id : null);
    }

    /**
     * A document is ACCEPTED before its delivery builds the AttachedDocument and the PDF: while that delivery is still
     * to run, the export waits for it rather than leave the document out of the ZIP. One whose delivery died has no
     * files, and goes only in the CSV.
     */
    private static void awaitDelivery(List<DocumentEntity> page) {
        List<UUID> accepted = page.stream()
                .filter(doc -> doc.status == DocumentStatus.ACCEPTED)
                .map(doc -> doc.id)
                .toList();
        if (accepted.isEmpty()) {
            return;
        }
        long delivering = JobEntity.count(
                "jobType = ?1 and referenceId in ?2 and status in ?3",
                JobTypes.DELIVER_DOCUMENT,
                accepted,
                List.of("PENDING", "RUNNING"));
        if (delivering > 0) {
            throw new RetryLater(DELIVERY_WAIT, delivering + " documents are still being delivered");
        }
    }

    /** The numbers of the invoices the page's notes correct. */
    private static Map<UUID, String> referencedNumbers(UUID accountId, List<DocumentEntity> page) {
        List<UUID> ids = page.stream()
                .map(doc -> doc.referencedDocumentId)
                .filter(id -> id != null)
                .distinct()
                .toList();
        if (ids.isEmpty()) {
            return Map.of();
        }
        Map<UUID, String> numbers = new HashMap<>();
        DocumentEntity.<DocumentEntity>list("accountId = ?1 and id in ?2", accountId, ids)
                .forEach(doc -> numbers.put(doc.id, doc.fullNumber()));
        return numbers;
    }

    /** The AttachedDocument and the PDF, when the document has them (only an accepted one does). */
    private static List<String> fileKeys(UUID documentId) {
        List<String> keys = new ArrayList<>(2);
        for (Kind kind : List.of(Kind.ATTACHED_DOCUMENT, Kind.PDF)) {
            DocumentArtifactEntity.findLatest(documentId, kind).ifPresent(artifact -> keys.add(artifact.s3Key));
        }
        return keys;
    }

    private void add(ZipOutputStream zip, Line line, Set<String> folders) throws IOException {
        if (line.fileKeys().isEmpty()) {
            return;
        }
        String folder = folder(line);
        // Prefix and number are separate, but the name joins them: "A1" + "23" and "A" + "123" are both "A123".
        for (int copy = 2; !folders.add(folder); copy++) {
            folder = folder(line) + "-" + copy;
        }
        for (String key : line.fileKeys()) {
            zip.putNextEntry(new ZipEntry(folder + "/" + key.substring(key.lastIndexOf('/') + 1)));
            zip.write(storage.get(key));
            zip.closeEntry();
        }
    }

    /**
     * "900123456/facturas/SETP990000001": a number is unique only per issuer and type (the PDF is named by it),
     * and a NIT per account and environment.
     */
    private static String folder(Line line) {
        String type = switch (line.doc().documentType) {
            case INVOICE -> "facturas";
            case CREDIT_NOTE -> "notas-credito";
            case DEBIT_NOTE -> "notas-debito";
            case POS_TICKET -> "tiquetes-pos";
            case POS_ADJUSTMENT_NOTE -> "notas-ajuste-pos";
        };
        return line.issuer().nit() + "/" + type + "/" + line.doc().fullNumber();
    }

    @Override
    public void onDead(JobEntity job, String reason) {
        fail(job.referenceId, reason);
    }

    /** An export still in progress fails: its requester is told, and the files an attempt left go. */
    public void fail(UUID exportId, String reason) {
        DocumentExportEntity failed = QuarkusTransaction.requiringNew()
                .call(() -> DocumentExportEntity.lock(exportId)
                        .filter(export -> export.status == DocumentExportEntity.Status.PENDING)
                        .map(export -> {
                            export.fail(reason);
                            notice(export);
                            return export;
                        })
                        .orElse(null));
        if (failed != null) {
            deleteFiles(failed);
        }
    }

    /** Must run in a transaction. */
    private void notice(DocumentExportEntity export) {
        if (export.createdByEmail == null) {
            return;
        }
        Map<String, String> data = new HashMap<>();
        data.put("exportId", export.id.toString());
        data.put("environment", export.environment.name());
        data.put("status", export.status.name());
        data.put("from", export.issuedFrom.toString());
        data.put("to", export.issuedTo.toString());
        data.put("files", Boolean.toString(export.includeFiles));
        Optional.ofNullable(export.documents).ifPresent(count -> data.put("documents", count.toString()));
        Optional.ofNullable(export.expiresAt)
                .ifPresent(until -> data.put(
                        "availableUntil",
                        until.atZoneSameInstant(Dates.BOGOTA).toLocalDate().toString()));
        notifications.request(export.accountId, NotificationKind.EXPORT_FINISHED, "export_finished:" + export.id, data);
    }
}
