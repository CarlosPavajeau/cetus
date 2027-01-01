package com.cantte.cetus.worker.exports;

import com.cantte.cetus.domain.model.DocumentStatus;
import com.cantte.cetus.domain.model.DocumentType;
import com.cantte.cetus.domain.model.Party;
import com.cantte.cetus.domain.text.SpreadsheetCsv;
import com.cantte.cetus.persistence.entity.DocumentEntity;
import java.io.IOException;
import java.io.Writer;
import java.math.BigDecimal;
import java.util.List;

/**
 * One line per document, as a {@link SpreadsheetCsv}. Amounts use a decimal comma, which Excel in Spanish reads
 * as numbers next to the semicolon separator; dates are ISO (yyyy-mm-dd), which it reads as dates.
 */
final class DocumentExportCsv {

    static final List<String> HEADER = List.of(
            "Tipo",
            "Número",
            "CUFE/CUDE",
            "Fecha de emisión",
            "Hora de emisión",
            "Fecha de vencimiento",
            "NIT del emisor",
            "Emisor",
            "Identificación del cliente",
            "Cliente",
            "Moneda",
            "Subtotal",
            "Descuentos",
            "Cargos",
            "Impuestos",
            "Anticipos",
            "Total a pagar",
            "Estado",
            "Motivo",
            "Documento referenciado",
            "Referencia externa");

    /** The issuer of a document, as the CSV names it. */
    record Issuer(String nit, String name) {}

    private DocumentExportCsv() {}

    static void start(Writer writer) throws IOException {
        SpreadsheetCsv.bom(writer);
        SpreadsheetCsv.line(writer, HEADER);
    }

    /** @param referenced the number of the invoice a note corrects, or null */
    static void line(Writer writer, DocumentEntity doc, Issuer issuer, String referenced) throws IOException {
        Party customer = doc.customer;
        SpreadsheetCsv.line(
                writer,
                List.of(
                        type(doc.documentType),
                        doc.fullNumber(),
                        text(doc.cufe),
                        doc.issueDate.toString(),
                        doc.issueTime == null ? "" : doc.issueTime.withNano(0).toString(),
                        doc.dueDate == null ? "" : doc.dueDate.toString(),
                        issuer.nit(),
                        issuer.name(),
                        customer == null ? "" : text(customer.identificationNumber()),
                        customer == null ? "" : text(customer.legalName()),
                        text(doc.currency),
                        amount(doc.lineExtensionAmount),
                        amount(doc.allowanceTotalAmount),
                        amount(doc.chargeTotalAmount),
                        taxes(doc),
                        amount(doc.prepaidAmount),
                        amount(doc.payableAmount),
                        status(doc.status),
                        reason(doc),
                        text(referenced),
                        text(doc.externalReference)));
    }

    /** UBL's TaxInclusiveAmount is the line extension plus the taxes. */
    private static String taxes(DocumentEntity doc) {
        if (doc.taxInclusiveAmount == null || doc.lineExtensionAmount == null) {
            return "";
        }
        return amount(doc.taxInclusiveAmount.subtract(doc.lineExtensionAmount));
    }

    static String amount(BigDecimal value) {
        return value == null ? "" : value.toPlainString().replace('.', ',');
    }

    private static String reason(DocumentEntity doc) {
        return switch (doc.status) {
            case REJECTED ->
                doc.dianErrors.isEmpty() ? text(doc.dianStatusMessage) : String.join(" | ", doc.dianErrors);
            case FAILED -> text(doc.dianStatusMessage);
            default -> "";
        };
    }

    private static String type(DocumentType type) {
        return switch (type) {
            case INVOICE -> "Factura";
            case CREDIT_NOTE -> "Nota crédito";
            case DEBIT_NOTE -> "Nota débito";
            case POS_TICKET -> "Tiquete POS";
            case POS_ADJUSTMENT_NOTE -> "Nota de ajuste POS";
        };
    }

    private static String status(DocumentStatus status) {
        return switch (status) {
            case ACCEPTED -> "Aceptada";
            case REJECTED -> "Rechazada";
            case FAILED -> "Fallida";
            case RECEIVED, PROCESSING, SUBMITTED -> "En proceso";
        };
    }

    private static String text(String value) {
        return value == null ? "" : value;
    }
}
