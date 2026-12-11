package com.cantte.cetus.api.exports;

import com.cantte.cetus.api.audit.RequestOriginResolver;
import com.cantte.cetus.api.console.ConsoleContext;
import com.cantte.cetus.api.error.ProblemDetail;
import com.cantte.cetus.api.exports.ExportViews.ExportFileUrl;
import com.cantte.cetus.api.exports.ExportViews.ExportPage;
import com.cantte.cetus.api.exports.ExportViews.ExportRequest;
import com.cantte.cetus.api.exports.ExportViews.ExportView;
import com.cantte.cetus.aws.DocumentStorage;
import com.cantte.cetus.domain.Ids;
import com.cantte.cetus.domain.model.Environment;
import com.cantte.cetus.jobs.JobQueue;
import com.cantte.cetus.jobs.JobTypes;
import com.cantte.cetus.persistence.audit.AuditAction;
import com.cantte.cetus.persistence.audit.AuditLog;
import com.cantte.cetus.persistence.entity.DocumentEntity;
import com.cantte.cetus.persistence.entity.DocumentExportEntity;
import com.cantte.cetus.persistence.entity.IssuerEntity;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;

/**
 * Documents of a period exported to files, as the console asks for and downloads them. The worker builds the files
 * (BUILD_DOCUMENT_EXPORT); an account has one export in progress at a time.
 */
@Path("/console/document-exports")
@Produces(MediaType.APPLICATION_JSON)
@APIResponse(
        responseCode = "404",
        description = "Not Found",
        content =
                @Content(mediaType = ProblemDetail.MEDIA_TYPE, schema = @Schema(implementation = ProblemDetail.class)))
public class ConsoleExportResource {

    static final int PAGE_MAX = 50;

    @Inject
    ConsoleContext context;

    @Inject
    JobQueue jobs;

    @Inject
    AuditLog auditLog;

    @Inject
    RequestOriginResolver origin;

    @Inject
    DocumentStorage storage;

    @Inject
    EntityManager em;

    @ConfigProperty(name = "cetus.exports.max-documents")
    int maxDocuments;

    @ConfigProperty(name = "cetus.exports.max-documents-with-files")
    int maxDocumentsWithFiles;

    @ConfigProperty(name = "cetus.storage.download-ttl")
    Duration downloadTtl;

    @POST
    @Transactional
    @APIResponse(
            responseCode = "202",
            description = "Accepted",
            content =
                    @Content(
                            mediaType = MediaType.APPLICATION_JSON,
                            schema = @Schema(implementation = ExportView.class)))
    @APIResponse(
            responseCode = "409",
            description = "Conflict",
            content =
                    @Content(
                            mediaType = ProblemDetail.MEDIA_TYPE,
                            schema = @Schema(implementation = ProblemDetail.class)))
    @APIResponse(
            responseCode = "422",
            description = "Unprocessable Entity",
            content =
                    @Content(
                            mediaType = ProblemDetail.MEDIA_TYPE,
                            schema = @Schema(implementation = ProblemDetail.class)))
    public Response create(@Valid @NotNull ExportRequest request) {
        UUID accountId = context.accountId();
        String issuerName = null;
        if (request.issuerId() != null) {
            IssuerEntity issuer = IssuerEntity.findForAccount(accountId, request.issuerId())
                    .filter(found -> found.environment == request.environment())
                    .orElseThrow(() -> new NotFoundException("Issuer not found"));
            issuerName = issuer.legalName;
        }
        if (request.from().isAfter(request.to())) {
            throw problem(422, "invalid_period", "The period starts after it ends");
        }
        if (!request.to().isBefore(request.from().plusYears(1))) {
            throw problem(422, "period_too_long", "The period can span one year at most");
        }
        // Two requests at once would both find no export in progress; the unique index would fail the second.
        em.createNativeQuery("SELECT 1 FROM pg_advisory_xact_lock(hashtextextended(:key, 0))")
                .setParameter("key", "exports:" + accountId)
                .getSingleResult();
        if (DocumentExportEntity.hasOpen(accountId)) {
            throw problem(409, "export_in_progress", "The account already has an export in progress; wait for it");
        }

        DocumentExportEntity export = new DocumentExportEntity();
        export.id = Ids.newId();
        export.accountId = accountId;
        export.environment = request.environment();
        export.issuedFrom = request.from();
        export.issuedTo = request.to();
        export.issuerId = request.issuerId();
        export.documentType = request.type();
        export.documentStatus = request.status();
        export.includeFiles = request.includeFiles();
        export.createdBy = context.userId();
        export.createdByEmail = context.email().orElse(null);

        long count = DocumentEntity.countForAccount(accountId, export.search());
        if (count == 0) {
            throw problem(422, "nothing_to_export", "No document matches the period and filters");
        }
        int max = export.includeFiles ? maxDocumentsWithFiles : maxDocuments;
        if (count > max) {
            throw problem(
                    422,
                    "export_too_large",
                    "%d documents match; an export %s holds %d at most, so shorten the period or add filters"
                            .formatted(count, export.includeFiles ? "with files" : "without files", max));
        }
        export.persist();
        jobs.enqueue(JobTypes.BUILD_DOCUMENT_EXPORT, export.id, accountId);
        Map<String, Object> details = new HashMap<>();
        details.put("environment", export.environment);
        details.put("from", export.issuedFrom.toString());
        details.put("to", export.issuedTo.toString());
        details.put("documents", count);
        details.put("includeFiles", export.includeFiles);
        auditLog.record(
                accountId,
                context.actor(),
                origin.resolve(),
                AuditAction.DOCUMENT_EXPORT_REQUESTED,
                "document_export",
                export.id,
                details);
        DocumentExportEntity.flush();
        return Response.accepted(ExportView.from(export, issuerName)).build();
    }

    /** Newest first: pass the previous page's {@code nextCursor} as {@code before}. */
    @GET
    @Transactional
    @APIResponse(responseCode = "200", description = "OK")
    public ExportPage list(
            @QueryParam("environment") @NotNull Environment environment,
            @QueryParam("before") UUID before,
            @QueryParam("limit") @DefaultValue("20") int limit) {
        UUID accountId = context.accountId();
        int size = Math.clamp(limit, 1, PAGE_MAX);
        List<DocumentExportEntity> rows = DocumentExportEntity.pageForAccount(accountId, environment, before, size + 1);
        List<DocumentExportEntity> page = rows.subList(0, Math.min(size, rows.size()));
        Map<UUID, String> issuerNames = issuerNames(accountId, page);
        List<ExportView> items = page.stream()
                .map(export ->
                        ExportView.from(export, export.issuerId == null ? null : issuerNames.get(export.issuerId)))
                .toList();
        return new ExportPage(items, rows.size() > size ? page.getLast().id : null);
    }

    /** A short-lived URL to download the CSV or the ZIP of a ready export. */
    @GET
    @Path("/{id}/files/{file}")
    @Transactional
    @APIResponse(responseCode = "200", description = "OK")
    public ExportFileUrl file(@PathParam("id") UUID id, @PathParam("file") String file) {
        DocumentExportEntity export = DocumentExportEntity.findForAccount(context.accountId(), id)
                .orElseThrow(() -> new NotFoundException("Export not found"));
        String key = switch (file) {
            case "csv" -> export.csvKey;
            case "zip" -> export.zipKey;
            default -> throw new NotFoundException("Unknown file " + file + "; use csv or zip");
        };
        // The link never outlives the export: its files go once it expires.
        Duration left = export.status == DocumentExportEntity.Status.READY
                ? Duration.between(OffsetDateTime.now(), export.expiresAt)
                : Duration.ZERO;
        if (!left.isPositive() || key == null) {
            throw problem(404, "file_not_available", "The " + file + " file of this export is not available");
        }
        Duration ttl = left.compareTo(downloadTtl) < 0 ? left : downloadTtl;
        DocumentStorage.PresignedUrl url = storage.presignGet(key, ttl, key.substring(key.lastIndexOf('/') + 1));
        return new ExportFileUrl(url.url(), url.expiresAt().atOffset(ZoneOffset.UTC));
    }

    /** Someone removed from the organization: the exports they asked for stop emailing them. */
    @DELETE
    @Path("/requesters/{userId}")
    @Transactional
    @APIResponse(responseCode = "204", description = "No Content")
    public void forgetRequester(@PathParam("userId") @NotBlank @Size(max = 100) String userId) {
        DocumentExportEntity.forgetRequester(context.accountId(), userId);
    }

    private static Map<UUID, String> issuerNames(UUID accountId, List<DocumentExportEntity> exports) {
        List<UUID> ids = exports.stream()
                .map(export -> export.issuerId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (ids.isEmpty()) {
            return Map.of();
        }
        return IssuerEntity.<IssuerEntity>list("accountId = ?1 and id in ?2", accountId, ids).stream()
                .collect(Collectors.toMap(issuer -> issuer.id, issuer -> issuer.legalName));
    }

    private static WebApplicationException problem(int status, String code, String detail) {
        return new WebApplicationException(ProblemDetail.response(status, code, detail));
    }
}
