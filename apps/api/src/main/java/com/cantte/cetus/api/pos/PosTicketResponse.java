package com.cantte.cetus.api.pos;

import com.cantte.cetus.api.documents.DeliveryView;
import com.cantte.cetus.api.invoices.InvoiceResponse;
import com.cantte.cetus.domain.dian.QrCode;
import com.cantte.cetus.domain.model.DocumentStatus;
import com.cantte.cetus.domain.model.Environment;
import com.cantte.cetus.persistence.entity.DocumentEntity;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

public record PosTicketResponse(
        @Schema(description = "Identificador del tiquete en Cetus.")
        UUID id,

        @Schema(description = "Ambiente en que se emitió: el de la llave.")
        Environment environment,

        @Schema(description = "Emisor que lo emitió.") UUID issuerId,

        @Schema(description = "Número completo, con el prefijo del rango.", example = "POSS1")
        String number,

        @Schema(description = "Estado ante la DIAN.") DocumentStatus status,

        @Schema(
                nullable = true,
                description = "CUDE: código único del tiquete ante la DIAN. Nulo hasta que Cetus lo firma.")
        String cude,

        @Schema(
                nullable = true,
                description = "La dirección del código QR, para imprimirla en tu recibo. Nula mientras no hay CUDE.")
        String qrUrl,

        @Schema(
                description = "Fecha de emisión, en hora de Colombia. Puede cambiar si Cetus firma el documento un día "
                        + "distinto al de su creación: la definitiva es la del evento `pos_ticket.accepted` y la de "
                        + "`GET`.")
        LocalDate issueDate,

        @Schema(description = "Moneda ISO 4217.", example = "COP")
        String currency,

        @Schema(description = "Totales calculados por Cetus.")
        InvoiceResponse.Totals totals,

        @Schema(description = "Respuesta de la DIAN.") InvoiceResponse.Dian dian,

        @Schema(nullable = true, description = "Tu referencia, si la enviaste.")
        String externalReference,

        @Schema(description = "Cuándo Cetus lo recibió.") OffsetDateTime createdAt,

        @Schema(description = "Entregas del tiquete aceptado al comprador.")
        List<DeliveryView> deliveries) {

    static PosTicketResponse from(DocumentEntity doc) {
        return of(doc, DeliveryView.of(doc.id));
    }

    /** A ticket created in the current transaction, which cannot have deliveries yet. */
    static PosTicketResponse created(DocumentEntity doc) {
        return of(doc, List.of());
    }

    private static PosTicketResponse of(DocumentEntity doc, List<DeliveryView> deliveries) {
        return new PosTicketResponse(
                doc.id,
                doc.environment,
                doc.issuerId,
                doc.fullNumber(),
                doc.status,
                doc.cufe,
                doc.cufe == null ? null : QrCode.url(doc.environment) + doc.cufe,
                doc.issueDate,
                doc.currency,
                new InvoiceResponse.Totals(
                        doc.lineExtensionAmount, doc.taxExclusiveAmount, doc.taxInclusiveAmount, doc.payableAmount),
                InvoiceResponse.Dian.of(doc.dianStatusCode, doc.dianStatusMessage, doc.dianErrors, doc.validatedAt),
                doc.externalReference,
                doc.createdAt,
                deliveries);
    }
}
