package com.cantte.cetus.domain.dian;

import com.cantte.cetus.domain.dian.FixHint.FixIn;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Fix hints for the DIAN rules that show up most often, from the production ranking, the habilitación and the
 * annex 1.9. Any other rule has none: the DIAN's message is all there is. Each rule has an entry with the same
 * texts in the documentation's error catalog (apps/docs errores.mdx).
 */
public final class DianFixHints {

    /** The documentation's error catalog; a rule's entry is its code in lower case. */
    public static final String DOCS_URL = "https://cetus-docs.cantte.com/errores#";

    private static final Map<String, FixHint> HINTS = Map.ofEntries(
            hint(
                    "90",
                    "La DIAN ya tenía registrado este documento.",
                    "Un documento con el mismo CUFE o CUDE ya había sido validado. Consulta su estado en el portal de"
                            + " la DIAN antes de volver a emitirlo.",
                    null,
                    null),
            hint(
                    "FAJ43b",
                    "El nombre del emisor no coincide con el del RUT.",
                    "Edita los datos tributarios del emisor y copia la razón social exactamente como aparece en el"
                            + " RUT.",
                    null,
                    FixIn.ISSUER),
            hint(
                    "DAJ39",
                    "El emisor no figura como responsable de IVA.",
                    "La DIAN espera el tributo 01 (IVA). Si el emisor sí es responsable de IVA, actualízalo en sus"
                            + " datos tributarios; si no lo es, puedes ignorar este aviso.",
                    null,
                    FixIn.ISSUER),
            hint(
                    "CBF04",
                    "La descripción de la corrección no es la del concepto.",
                    "La nota crédito debe llevar el nombre del concepto de corrección de la tabla 13.2.4 del anexo;"
                            + " el motivo libre va en las notas.",
                    "concept",
                    null),
            hint(
                    "DBF04",
                    "La descripción de la corrección no es la del concepto.",
                    "La nota débito debe llevar el nombre del concepto de corrección de la tabla 13.2.5 del anexo;"
                            + " el motivo libre va en las notas.",
                    "concept",
                    null),
            hint(
                    "CAK55",
                    "El cliente no tiene correo electrónico.",
                    "La DIAN acepta el documento, pero espera el correo del adquiriente. Agrégalo al cliente: sin"
                            + " correo, Cetus tampoco puede enviarle el documento.",
                    "customer.email",
                    FixIn.CUSTOMER),
            hint(
                    "RUT01",
                    "La DIAN todavía no valida el estado del RUT.",
                    "Es un aviso informativo de la DIAN. No tienes que corregir nada.",
                    null,
                    null),
            hint(
                    "FAK26",
                    "Una responsabilidad tributaria del cliente no está en la lista de la DIAN.",
                    "Revisa las responsabilidades del cliente contra su RUT. Si no las conoces, deja solo R-99-PN"
                            + " (no responsable).",
                    "customer.taxLevelCodes",
                    FixIn.CUSTOMER),
            hint(
                    "FAB10a",
                    "El prefijo no corresponde a la resolución de numeración.",
                    "Revisa en la página del emisor que el prefijo del rango sea el mismo de la resolución que"
                            + " muestra el portal de la DIAN.",
                    null,
                    FixIn.NUMBERING),
            hint(
                    "FAD06",
                    "El CUFE no corresponde a los datos de la factura.",
                    "Suele deberse a una clave técnica mal registrada en el rango de numeración. Compárala con la que"
                            + " muestra el portal de la DIAN para la resolución.",
                    null,
                    FixIn.NUMBERING));

    private DianFixHints() {}

    /** The rules with a hint. */
    public static Set<String> rules() {
        return HINTS.keySet();
    }

    /** Empty for a rule without a hint. */
    public static Optional<FixHint> of(String rule) {
        return Optional.ofNullable(HINTS.get(rule));
    }

    private static Map.Entry<String, FixHint> hint(
            String rule, String cause, String action, String field, FixIn fixIn) {
        return Map.entry(rule, new FixHint(cause, action, field, fixIn, DOCS_URL + rule.toLowerCase(Locale.ROOT)));
    }
}
