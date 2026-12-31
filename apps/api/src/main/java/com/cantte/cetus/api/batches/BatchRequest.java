package com.cantte.cetus.api.batches;

import com.cantte.cetus.api.invoices.InvoiceRequest;
import com.cantte.cetus.api.invoices.InvoiceRequest.LineTax;
import com.cantte.cetus.domain.model.IdentificationType;
import com.cantte.cetus.domain.model.PersonType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * Invoices to issue together. Each item is an invoice whose customer and lines may point at the catalogs: the
 * fields it leaves out come from the catalog entry with the same identification or product code. The items are
 * validated one by one when the batch is received, so {@code items} only checks its size here.
 */
@Schema(description = "Facturas para emitir juntas.")
public record BatchRequest(
        @Schema(description = "Emisor de todas las facturas; fija el ambiente.") @NotNull
        UUID issuerId,

        @Schema(description = "Nombre del archivo del que salen las facturas.")
        @Size(max = 255)
        @Pattern(regexp = "[^\\p{Cntrl}]*")
        String fileName,

        @Schema(description = "SHA-256 del archivo, en hexadecimal.") @Pattern(regexp = "[0-9a-f]{64}")
        String fileSha256,

        @Schema(description = "De 1 a 1000 facturas.") @NotEmpty @Size(max = BatchRequest.ITEMS_MAX)
        List<@NotNull Item> items) {

    public static final int ITEMS_MAX = 1000;

    @Schema(name = "BatchItem", description = "Una factura del lote.")
    public record Item(
            @Schema(description = "Tu referencia de la factura, única en el lote.", example = "ARR-2026-11-001")
            @NotBlank
            @Size(max = 40)
            @Pattern(regexp = "[^\\p{Cntrl}]*")
            String reference,

            @Schema(description = "Moneda ISO 4217. Por ahora solo `COP`, el valor por defecto.")
            @Pattern(regexp = "[A-Z]{3}")
            String currency,

            @Schema(description = "El adquiriente: a quien se le factura.") @NotNull @Valid
            Customer customer,

            @Schema(description = "Forma y medio de pago.") @NotNull @Valid
            InvoiceRequest.Payment payment,

            @Schema(description = "Lo que se factura, de 1 a 500 líneas.") @NotEmpty @Size(max = 500)
            List<@Valid @NotNull Line> lines,

            @Schema(description = "Notas libres que aparecen en el documento.") @Size(max = 20)
            List<@NotNull @Size(max = 500) String> notes) {}

    @Schema(
            name = "BatchCustomer",
            description = "El adquiriente. Si su identificación está en el catálogo de clientes, los campos vacíos "
                    + "se toman de allí.")
    public record Customer(
            @Schema(description = "Persona natural o jurídica. Obligatoria si no está en el catálogo.")
            PersonType personType,

            @Schema(description = "Tipo de documento de identificación.") @NotNull
            IdentificationType identificationType,

            @Schema(
                    description = "Número de identificación, sin dígito de verificación: busca al cliente en el "
                            + "catálogo.",
                    example = "900123456")
            @NotBlank
            @Size(max = 20)
            String identificationNumber,

            @Schema(
                    description = "Dígito de verificación, solo para un NIT. Si lo envías, Cetus comprueba que "
                            + "corresponda; si no, lo calcula.")
            @Pattern(regexp = "\\d")
            String checkDigit,

            @Schema(description = "Razón social o nombre completo. Obligatorio si no está en el catálogo.")
            @Size(max = 450)
            String legalName,

            @Schema(description = "Nombre comercial.") @Size(max = 450)
            String tradeName,

            @Schema(description = "Responsabilidades fiscales del RUT, como en `POST /v1/invoices`.") @Size(max = 5)
            List<@NotNull @Pattern(regexp = InvoiceRequest.TAX_LEVEL_CODE) String> taxLevelCodes,

            @Schema(description = "Si es responsable de IVA.")
            InvoiceRequest.CustomerTaxScheme taxScheme,

            @Schema(description = "Dirección del adquiriente.") @Valid
            InvoiceRequest.AddressInput address,

            @Schema(description = "Correo al que Cetus entrega la factura cuando la DIAN la acepta.")
            @Size(max = 254)
            @Email(regexp = InvoiceRequest.EMAIL)
            String email,

            @Schema(description = "Teléfono.") @Size(max = 50) @Pattern(regexp = InvoiceRequest.PHONE)
            String phone) {}

    @Schema(
            name = "BatchLine",
            description = "Una línea. Con un código del catálogo de productos, la descripción, la unidad, el precio "
                    + "y los impuestos vacíos se toman de allí.")
    public record Line(
            @Schema(
                    description = "Código del producto: busca la línea en el catálogo. Sin él, el código de la "
                            + "línea es la referencia más su posición.",
                    example = "ARR-1")
            @Size(max = 50)
            @Pattern(regexp = "[^\\p{Cntrl}]*")
            String productCode,

            @Schema(description = "Descripción. Obligatoria si el producto no está en el catálogo.") @Size(max = 300)
            String description,

            @Schema(description = "Cantidad, mayor que cero.", example = "1")
            @NotNull
            @Positive
            @Digits(integer = 14, fraction = 6)
            BigDecimal quantity,

            @Schema(
                    description =
                            "Código de unidad de medida de la DIAN (tabla 13.3.6 del anexo). Por defecto, `94` (unidad).")
            @Pattern(regexp = InvoiceRequest.DIAN_CODE)
            String unitCode,

            @Schema(
                    description = "Precio unitario antes de impuestos. Obligatorio si el producto no está en el "
                            + "catálogo.")
            @PositiveOrZero
            @Digits(integer = 14, fraction = 6)
            BigDecimal unitPrice,

            @Schema(
                    description = "Impuestos de la línea. Si el producto está en el catálogo y no los envías, se "
                            + "toman de allí.")
            @Size(max = 5)
            List<@Valid @NotNull LineTax> taxes) {}
}
