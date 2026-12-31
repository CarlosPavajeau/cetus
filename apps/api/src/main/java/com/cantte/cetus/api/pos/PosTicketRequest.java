package com.cantte.cetus.api.pos;

import com.cantte.cetus.api.invoices.InvoiceRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * Public contract of POST /v1/pos-tickets. An invoice request where the customer is optional, plus the cash
 * register of the sale.
 */
@Schema(description = "Un tiquete POS: el documento equivalente electrónico de una venta en caja.")
public record PosTicketRequest(
        @Schema(description = "Emisor que vende. Omítelo si solo uno de tus emisores puede emitir con esta llave.")
        UUID issuerId,

        @Schema(
                description = "Tu referencia, por ejemplo el número de la venta. Vuelve en las respuestas y los "
                        + "webhooks.",
                example = "V-2041")
        @Size(max = 100)
        String externalReference,

        @Schema(description = "Moneda ISO 4217. Por ahora solo `COP`, el valor por defecto.", example = "COP")
        @Pattern(regexp = "[A-Z]{3}")
        String currency,

        @Schema(
                description = "El comprador, si se identifica. Sin él, el tiquete sale a \"Consumidor Final\" "
                        + "(`222222222222`), que no sirve de soporte de costos, deducciones ni IVA descontable.")
        @Valid
        InvoiceRequest.Customer customer,

        @Schema(description = "La caja en la que se vendió.") @NotNull @Valid
        Register register,

        @Schema(description = "Puntos acumulados por el comprador, si tienes un programa. Por defecto, 0.")
        @PositiveOrZero
        Long buyerPoints,

        @Schema(description = "Forma y medio de pago.") @NotNull @Valid
        InvoiceRequest.Payment payment,

        @Schema(description = "Lo que se vende, de 1 a 500 líneas.") @NotEmpty @Size(max = 500)
        List<InvoiceRequest.@Valid @NotNull Line> lines,

        @Schema(description = "Notas libres que aparecen en el documento.") @Size(max = 20)
        List<@NotNull @Size(max = 500) String> notes) {

    /**
     * One line with something in it: what goes on a single line of the XML and the PDF. The first run takes only
     * blanks, so there is one way to match and a long value is refused in linear time.
     */
    static final String SINGLE_LINE =
            "[^\\S\\r\\n\\u0085\\u2028\\u2029]*[^\\s\\u0085\\u2028\\u2029][^\\r\\n\\u0085\\u2028\\u2029]*";

    @Schema(name = "PosRegister", description = "Los datos de la caja que la DIAN exige en el tiquete.")
    public record Register(
            @Schema(description = "Placa o serial de la caja.", example = "CAJA-001")
            @NotBlank
            @Size(max = 100)
            @Pattern(regexp = SINGLE_LINE)
            String plate,

            @Schema(description = "Dónde está la caja.", example = "Tienda Centro, Calle 10 # 5-20")
            @NotBlank
            @Size(max = 100)
            @Pattern(regexp = SINGLE_LINE)
            String location,

            @Schema(description = "Nombre del cajero.", example = "Ana Pérez")
            @NotBlank
            @Size(max = 100)
            @Pattern(regexp = SINGLE_LINE)
            String cashier,

            @Schema(description = "Tipo de caja. Por defecto, `Caja`.", example = "Caja")
            @Size(max = 100)
            @Pattern(regexp = SINGLE_LINE)
            String type,

            @Schema(description = "Código de la venta en tu sistema.", example = "V-2041")
            @NotBlank
            @Size(max = 100)
            @Pattern(regexp = SINGLE_LINE)
            String saleCode) {}
}
