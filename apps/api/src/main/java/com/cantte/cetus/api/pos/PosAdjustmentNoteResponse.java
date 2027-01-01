package com.cantte.cetus.api.pos;

import com.cantte.cetus.api.documents.DeliveryView;
import com.cantte.cetus.api.invoices.InvoiceResponse;
import com.cantte.cetus.domain.dian.QrCode;
import com.cantte.cetus.domain.model.DocumentStatus;
import com.cantte.cetus.domain.model.Environment;
import com.cantte.cetus.domain.model.PosAdjustmentConcept;
import com.cantte.cetus.persistence.entity.DocumentEntity;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

public record PosAdjustmentNoteResponse(
        @Schema(description = "Identificador de la nota en Cetus.")
        UUID id,

        @Schema(description = "Ambiente en que se emitió: el de la llave.")
        Environment environment,

        @Schema(description = "Emisor que la emitió.") UUID issuerId,

        @Schema(description = "Número completo, con el prefijo del rango.", example = "NAPS1")
        String number,

        @Schema(description = "Estado ante la DIAN.") DocumentStatus status,

        @Schema(
                nullable = true,
                description = "CUDE: código único de la nota ante la DIAN. Nulo hasta que Cetus lo firma.")
        String cude,

        @Schema(
                nullable = true,
                description = "La dirección del código QR, para imprimirla en tu recibo. Nula mientras no hay CUDE.")
        String qrUrl,

        @Schema(
                description =
                        "Fecha de emisión, en hora de Colombia. Puede cambiar si Cetus firma el documento un día distinto al de su creación, porque la DIAN exige que sea la fecha de la firma: la definitiva es la del evento `*.accepted` y la de `GET`.")
        LocalDate issueDate,

        @Schema(description = "Moneda ISO 4217.", example = "COP")
        String currency,

        @Schema(description = "El tiquete que corrige.") PosTicketRef posTicket,
        @Schema(description = "Concepto de la nota.") PosAdjustmentConcept concept,

        @Schema(description = "Motivo de la nota, como lo enviaste.")
        String description,

        @Schema(description = "Totales calculados por Cetus.")
        InvoiceResponse.Totals totals,

        @Schema(description = "Respuesta de la DIAN.") InvoiceResponse.Dian dian,

        @Schema(nullable = true, description = "Tu referencia, si la enviaste.")
        String externalReference,

        @Schema(description = "Cuándo Cetus la recibió.") OffsetDateTime createdAt,

        @Schema(description = "Entregas de la nota aceptada al comprador.")
        List<DeliveryView> deliveries) {

    @Schema(description = "El tiquete que corrige una nota de ajuste.")
    public record PosTicketRef(
            @Schema(description = "Identificador del tiquete.")
            UUID id,

            @Schema(description = "Número del tiquete.", example = "POSS1")
            String number,

            @Schema(description = "CUDE del tiquete.") String cude) {}

    public static PosAdjustmentNoteResponse from(DocumentEntity note) {
        DocumentEntity ticket = DocumentEntity.findForAccount(
                        note.accountId, note.referencedDocumentId, note.environment)
                .orElseThrow();
        return new PosAdjustmentNoteResponse(
                note.id,
                note.environment,
                note.issuerId,
                note.fullNumber(),
                note.status,
                note.cufe,
                note.cufe == null ? null : QrCode.url(note.environment) + note.cufe,
                note.issueDate,
                note.currency,
                new PosTicketRef(ticket.id, ticket.fullNumber(), ticket.cufe),
                (PosAdjustmentConcept) note.concept(),
                note.correctionDescription,
                new InvoiceResponse.Totals(
                        note.lineExtensionAmount, note.taxExclusiveAmount, note.taxInclusiveAmount, note.payableAmount),
                InvoiceResponse.Dian.of(note.dianStatusCode, note.dianStatusMessage, note.dianErrors, note.validatedAt),
                note.externalReference,
                note.createdAt,
                DeliveryView.of(note.id));
    }
}
