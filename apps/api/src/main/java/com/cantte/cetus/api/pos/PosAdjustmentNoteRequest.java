package com.cantte.cetus.api.pos;

import com.cantte.cetus.api.documents.CorrectionRequest;
import com.cantte.cetus.api.invoices.InvoiceRequest;
import com.cantte.cetus.domain.model.PosAdjustmentConcept;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * Public contract of POST /v1/pos-adjustment-notes. The customer, currency and payment come from the
 * ticket. A CANCELLATION without lines credits the whole ticket.
 */
public record PosAdjustmentNoteRequest(
        @Schema(description = "El tiquete que se corrige. Debe estar aceptado por la DIAN.") @NotNull
        UUID posTicketId,

        @Schema(description = "Concepto de la nota (tabla 16.6 del anexo del documento equivalente).") @NotNull
        PosAdjustmentConcept concept,

        @Schema(description = "Motivo de la nota; aparece en el documento.", example = "El cliente devolvió la compra")
        @NotBlank
        @Size(max = 500)
        String description,

        @Schema(
                description =
                        "Líneas que se acreditan. Una anulación (`CANCELLATION`) sin líneas acredita el tiquete completo.")
        @Size(max = 500)
        List<InvoiceRequest.@Valid @NotNull Line> lines,

        @Schema(description = "Tu referencia. Vuelve en las respuestas y los webhooks.") @Size(max = 100)
        String externalReference,

        @Schema(description = "Notas libres que aparecen en el documento.") @Size(max = 20)
        List<@NotNull @Size(max = 500) String> notes)
        implements CorrectionRequest {}
