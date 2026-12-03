package com.cantte.cetus.api.batches;

import com.cantte.cetus.api.batches.BatchRequest.Item;
import com.cantte.cetus.domain.model.DocumentStatus;
import com.cantte.cetus.domain.model.Environment;
import com.cantte.cetus.persistence.entity.DocumentBatchEntity;
import com.cantte.cetus.persistence.entity.DocumentEntity;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** The public contract of {@code /v1/invoice-batches}. */
public final class InvoiceBatchViews {

    private InvoiceBatchViews() {}

    @Schema(
            name = "InvoiceBatchRequest",
            description = "Facturas para emitir juntas. Cada una se valida al recibir el lote: si alguna tiene "
                    + "errores, no se guarda ninguna.")
    public record Request(
            @Schema(
                    description = "Emisor de todas las facturas. Omítelo si solo uno de tus emisores puede emitir "
                            + "con esta llave.")
            UUID issuerId,

            @Schema(description = "De 1 a 1000 facturas.") @NotEmpty @Size(max = BatchRequest.ITEMS_MAX)
            List<@NotNull Item> items) {

        BatchRequest toBatch(UUID resolvedIssuerId) {
            return new BatchRequest(resolvedIssuerId, null, null, items);
        }
    }

    @Schema(name = "InvoiceBatchCreated", description = "El lote recibido, todavía sin documentos.")
    public record Created(
            @Schema(description = "Identificador del lote.") UUID id,
            @Schema(description = "Siempre `RECEIVED`.") BatchViews.Status status,

            @Schema(description = "Cantidad de facturas del lote.")
            int items) {}

    @Schema(name = "InvoiceBatchCounts", description = "Los documentos del lote por estado. Suman `items` del lote.")
    public record Counts(
            @Schema(description = "Aceptados por la DIAN.") long accepted,
            @Schema(description = "Rechazados por la DIAN.") long rejected,

            @Schema(description = "Fallidos: no se pudieron enviar a la DIAN.")
            long failed,

            @Schema(description = "Creados y todavía sin respuesta final de la DIAN.")
            long pending,

            @Schema(
                    description =
                            "Facturas que todavía no tienen documento o que no lo tendrán, si el lote se " + "detuvo.")
            long notCreated) {

        static Counts of(DocumentBatchEntity.Counts counts) {
            return new Counts(
                    counts.accepted(), counts.rejected(), counts.failed(), counts.pending(), counts.notCreated());
        }
    }

    @Schema(name = "InvoiceBatch", description = "Un lote de facturas y su avance.")
    public record Batch(
            @Schema(description = "Identificador del lote.") UUID id,
            @Schema(description = "Emisor de las facturas.") UUID issuerId,

            @Schema(description = "Ambiente de la llave con la que se envió.")
            Environment environment,

            @Schema(
                    description = "`RECEIVED` y `EXPANDING` mientras se crean los documentos, `PROCESSING` mientras "
                            + "la DIAN los valida; `COMPLETED`, `PARTIAL` (se detuvo antes de crear todos) y "
                            + "`FAILED` (no creó ninguno) son finales.")
            BatchViews.Status status,

            @Schema(description = "Cantidad de facturas del lote.")
            int items,

            @Schema(description = "Las facturas del lote por estado.")
            Counts counts,

            @Schema(
                    nullable = true,
                    description = "Por qué el lote dejó de crear documentos, como `insufficient_credits` o "
                            + "`numbering_range_insufficient`.")
            String stopReason,

            @Schema(description = "Cuando se recibió.") OffsetDateTime createdAt,

            @Schema(nullable = true, description = "Cuando terminó de crear documentos.")
            OffsetDateTime expandedAt,

            @Schema(nullable = true, description = "Cuando llegó a un estado final.")
            OffsetDateTime completedAt) {

        static Batch from(DocumentBatchEntity batch, DocumentBatchEntity.Counts counts) {
            return new Batch(
                    batch.id,
                    batch.issuerId,
                    batch.environment,
                    BatchViews.Status.of(batch.status),
                    batch.items,
                    Counts.of(counts),
                    batch.stopReason,
                    batch.createdAt,
                    batch.expandedAt,
                    batch.completedAt);
        }
    }

    @Schema(name = "InvoiceBatchDocument", description = "La factura creada para un ítem del lote.")
    public record Document(
            @Schema(description = "Identificador de la factura; consúltala con `GET /v1/invoices/{id}`.")
            UUID id,

            @Schema(description = "Posición del ítem en el lote, desde 0.")
            int position,

            @Schema(description = "Tu referencia del ítem.") String reference,

            @Schema(description = "Número con prefijo.", example = "SETP990000001")
            String number,

            @Schema(description = "Estado ante la DIAN.") DocumentStatus status,

            @Schema(nullable = true, description = "CUFE, cuando ya se generó.")
            String cufe,

            @Schema(nullable = true, description = "Mensaje de la DIAN si no fue aceptada.")
            String statusMessage) {

        static Document from(DocumentEntity doc) {
            return new Document(
                    doc.id,
                    doc.batchPosition,
                    doc.externalReference,
                    doc.fullNumber(),
                    doc.status,
                    doc.cufe,
                    doc.status == DocumentStatus.ACCEPTED ? null : doc.dianStatusMessage);
        }
    }

    @Schema(name = "InvoiceBatchDocumentPage", description = "Una página de las facturas del lote.")
    public record DocumentPage(
            @Schema(description = "Por posición.") List<Document> items,

            @Schema(nullable = true, description = "Pásalo como `after` para pedir la siguiente página.")
            Integer nextCursor) {}
}
