package com.cantte.cetus.api.exports;

import com.cantte.cetus.domain.model.DocumentStatus;
import com.cantte.cetus.domain.model.DocumentType;
import com.cantte.cetus.domain.model.Environment;
import com.cantte.cetus.persistence.entity.DocumentExportEntity;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

public final class ExportViews {

    private ExportViews() {}

    @Schema(
            name = "ExportStatus",
            description = "`PENDING` mientras se generan los archivos; `READY` cuando se pueden descargar, hasta"
                    + " `expiresAt`; `FAILED` si no se pudieron generar.")
    public enum Status {
        PENDING,
        READY,
        FAILED
    }

    /** The documents to export: those issued in the period that match every filter given. */
    public record ExportRequest(
            @NotNull Environment environment,
            @NotNull LocalDate from,
            @NotNull LocalDate to,
            UUID issuerId,
            DocumentType type,
            DocumentStatus status,
            boolean includeFiles) {}

    public record ExportView(
            UUID id,
            Environment environment,
            LocalDate from,
            LocalDate to,
            @Schema(nullable = true) UUID issuerId,
            @Schema(nullable = true) String issuerName,
            @Schema(nullable = true) DocumentType type,
            @Schema(nullable = true) DocumentStatus documentStatus,
            boolean includeFiles,
            Status status,
            @Schema(nullable = true) Integer documents,
            OffsetDateTime createdAt,
            @Schema(nullable = true) OffsetDateTime expiresAt) {

        static ExportView from(DocumentExportEntity export, String issuerName) {
            return new ExportView(
                    export.id,
                    export.environment,
                    export.issuedFrom,
                    export.issuedTo,
                    export.issuerId,
                    issuerName,
                    export.documentType,
                    export.documentStatus,
                    export.includeFiles,
                    Status.valueOf(export.status.name()),
                    export.documents,
                    export.createdAt,
                    export.expiresAt);
        }
    }

    public record ExportPage(
            List<ExportView> items, @Schema(nullable = true) UUID nextCursor) {}

    public record ExportFileUrl(String url, OffsetDateTime expiresAt) {}
}
