package com.cantte.cetus.api.invoices;

import com.cantte.cetus.domain.dian.DianFixHints;
import java.util.List;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

@Schema(description = "Lo que Cetus encontró al revisar una factura o una nota sin emitirla.")
public record DocumentValidation(
        @Schema(description = "Verdadero si ningún hallazgo es `ERROR`: la emisión la aceptaría ahora.")
        boolean valid,

        @Schema(nullable = true, description = "Emisor con el que se revisó. Nulo si no se pudo determinar.")
        UUID issuerId,

        @Schema(
                nullable = true,
                description =
                        "Totales que tendría el documento. Nulos si alguna línea no es válida o no hay líneas que calcular.")
        InvoiceResponse.Totals totals,

        @Schema(description = "Todo lo que Cetus encontró, no solo lo primero. Vacío si no hay nada que corregir.")
        List<Finding> findings) {

    public static DocumentValidation of(UUID issuerId, InvoiceResponse.Totals totals, List<Finding> findings) {
        boolean valid = findings.stream().noneMatch(finding -> finding.severity() == Severity.ERROR);
        return new DocumentValidation(valid, issuerId, totals, List.copyOf(findings));
    }

    @Schema(name = "ValidationFinding", description = "Algo que impediría emitir el documento o que conviene corregir.")
    public record Finding(
            @Schema(
                    description =
                            "Código de error que respondería la emisión del documento, o el de la regla de la DIAN si "
                                    + "la DIAN solo avisa.",
                    example = "line_price_invalid")
            String code,

            @Schema(description = "`ERROR` impide emitir el documento; `WARNING` no.")
            Severity severity,

            @Schema(description = "Qué está mal.", example = "Line 1 unit price must be greater than zero")
            String message,

            @Schema(
                    nullable = true,
                    description = "Campo de la petición afectado. Nulo si el dato no viaja en la petición.",
                    example = "lines[0].unitPrice")
            String field,

            @Schema(
                    nullable = true,
                    description = "Regla de la DIAN que este hallazgo evita. Nula si la regla es solo de Cetus.",
                    example = "FAW01")
            String dianRule,

            @Schema(nullable = true, description = "Cómo corregirlo. Nulo si la regla de la DIAN no tiene pista.")
            InvoiceResponse.FixHintView fixHint) {

        public static Finding of(String code, Severity severity, String message, String field, String dianRule) {
            InvoiceResponse.FixHintView hint = dianRule == null
                    ? null
                    : DianFixHints.of(dianRule)
                            .map(InvoiceResponse.FixHintView::of)
                            .orElse(null);
            return new Finding(code, severity, message, field, dianRule, hint);
        }
    }

    @Schema(name = "ValidationSeverity", description = "`ERROR` impide emitir el documento; `WARNING` no.")
    public enum Severity {
        ERROR,
        WARNING
    }
}
