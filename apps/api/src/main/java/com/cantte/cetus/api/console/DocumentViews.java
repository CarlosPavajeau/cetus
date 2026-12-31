package com.cantte.cetus.api.console;

import com.cantte.cetus.api.documents.DeliveryView;
import com.cantte.cetus.api.invoices.InvoiceRequest;
import com.cantte.cetus.api.invoices.InvoiceResponse;
import com.cantte.cetus.domain.calc.Amounts;
import com.cantte.cetus.domain.calc.CalculatedLine;
import com.cantte.cetus.domain.calc.CalculationResult;
import com.cantte.cetus.domain.calc.MonetaryTotals;
import com.cantte.cetus.domain.calc.TaxAmount;
import com.cantte.cetus.domain.model.Address;
import com.cantte.cetus.domain.model.DocumentStatus;
import com.cantte.cetus.domain.model.DocumentType;
import com.cantte.cetus.domain.model.Environment;
import com.cantte.cetus.domain.model.IdentificationType;
import com.cantte.cetus.domain.model.Party;
import com.cantte.cetus.domain.model.PaymentInfo;
import com.cantte.cetus.domain.model.PersonType;
import com.cantte.cetus.domain.model.TaxType;
import com.cantte.cetus.persistence.entity.DocumentEntity;
import com.cantte.cetus.persistence.entity.DocumentLineEntity;
import com.cantte.cetus.persistence.entity.DocumentTaxEntity;
import com.cantte.cetus.persistence.entity.IssuerEntity;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** What the console shows of the account's documents. */
public final class DocumentViews {

    private DocumentViews() {}

    public record DocumentSummary(
            UUID id,
            Environment environment,
            DocumentType documentType,
            String number,
            DocumentStatus status,
            LocalDate issueDate,
            UUID issuerId,
            String issuerName,
            String customerName,
            String customerIdentification,
            BigDecimal payable,
            String currency,
            @Schema(nullable = true) String externalReference,
            OffsetDateTime createdAt) {

        static DocumentSummary from(DocumentEntity doc, String issuerName) {
            return new DocumentSummary(
                    doc.id,
                    doc.environment,
                    doc.documentType,
                    doc.fullNumber(),
                    doc.status,
                    doc.issueDate,
                    doc.issuerId,
                    issuerName,
                    doc.customer.legalName(),
                    doc.customer.identificationNumber(),
                    doc.payableAmount,
                    doc.currency,
                    doc.externalReference,
                    doc.createdAt);
        }
    }

    public record DocumentPage(
            @Schema(description = "Newest first") List<DocumentSummary> items,

            @Schema(nullable = true, description = "Pass as before to get the next page")
            UUID nextCursor) {}

    public record DocumentDetail(
            UUID id,
            Environment environment,
            DocumentType documentType,
            String number,
            DocumentStatus status,

            @Schema(nullable = true, description = "CUFE of an invoice, CUDE of a note or a POS ticket")
            String cufe,

            LocalDate issueDate,
            @Schema(nullable = true) LocalDate dueDate,
            String currency,
            DocumentIssuer issuer,
            DocumentCustomer customer,

            @Schema(nullable = true, description = "How the invoice is paid; null for a note")
            DocumentPayment payment,

            List<DocumentLine> lines,

            @Schema(description = "Document-level subtotals by tax")
            List<DocumentTax> taxes,

            InvoiceResponse.Totals totals,
            InvoiceResponse.Dian dian,
            @Schema(nullable = true) String externalReference,
            OffsetDateTime createdAt,

            @Schema(description = "Credit notes of an invoice or adjustment notes of a POS ticket; empty for a note")
            List<DocumentNote> creditNotes,

            @Schema(description = "Debit notes of an invoice; empty for any other document")
            List<DocumentNote> debitNotes,

            @Schema(
                    nullable = true,
                    description = "What the credit or adjustment notes can still take; null for a note")
            BigDecimal balance,

            @Schema(nullable = true, description = "The invoice or POS ticket a note corrects")
            DocumentInvoice invoice,

            @Schema(nullable = true, description = "Correction concept of a note")
            String concept,

            @Schema(nullable = true, description = "The integrator's reason for a note")
            String description,

            List<DeliveryView> deliveries,

            @Schema(description = "Oldest first") List<DocumentTimeline.DocumentEvent> events) {

        static DocumentDetail from(DocumentEntity doc, IssuerEntity issuer) {
            boolean invoice = doc.documentType == DocumentType.INVOICE;
            boolean ticket = doc.documentType == DocumentType.POS_TICKET;
            DocumentEntity referenced = doc.referencedDocumentId == null
                    ? null
                    : DocumentEntity.findForAccount(doc.accountId, doc.referencedDocumentId, doc.environment)
                            .orElseThrow();
            return new DocumentDetail(
                    doc.id,
                    doc.environment,
                    doc.documentType,
                    doc.fullNumber(),
                    doc.status,
                    doc.cufe,
                    doc.issueDate,
                    doc.dueDate,
                    doc.currency,
                    new DocumentIssuer(issuer.id, issuer.legalName, issuer.nit, issuer.checkDigit),
                    DocumentCustomer.from(doc.customer),
                    (invoice || ticket) && doc.payment != null ? DocumentPayment.from(doc.payment) : null,
                    doc.lines.stream()
                            .map(line -> DocumentLine.from(line, doc.taxes))
                            .toList(),
                    doc.taxes.stream()
                            .filter(t -> t.line == null)
                            .map(DocumentTax::from)
                            .toList(),
                    new InvoiceResponse.Totals(
                            doc.lineExtensionAmount, doc.taxExclusiveAmount, doc.taxInclusiveAmount, doc.payableAmount),
                    InvoiceResponse.Dian.of(doc.dianStatusCode, doc.dianStatusMessage, doc.dianErrors, doc.validatedAt),
                    doc.externalReference,
                    doc.createdAt,
                    creditNotes(doc),
                    invoice ? DocumentNote.of(doc.id, DocumentType.DEBIT_NOTE) : List.of(),
                    invoice || ticket ? DocumentEntity.creditableBalance(doc) : null,
                    referenced == null
                            ? null
                            : new DocumentInvoice(referenced.id, referenced.fullNumber(), referenced.cufe),
                    doc.correctionConcept,
                    doc.correctionDescription,
                    DeliveryView.of(doc.id),
                    DocumentTimeline.of(doc));
        }

        private static List<DocumentNote> creditNotes(DocumentEntity doc) {
            return switch (doc.documentType) {
                case INVOICE -> DocumentNote.of(doc.id, DocumentType.CREDIT_NOTE);
                case POS_TICKET -> DocumentNote.of(doc.id, DocumentType.POS_ADJUSTMENT_NOTE);
                case CREDIT_NOTE, DEBIT_NOTE, POS_ADJUSTMENT_NOTE -> List.of();
            };
        }
    }

    public record DocumentPreview(
            List<PreviewLine> lines,

            @Schema(description = "Document-level subtotals by tax")
            List<DocumentTax> taxes,

            InvoiceResponse.Totals totals) {

        static DocumentPreview from(CalculationResult calculation) {
            MonetaryTotals totals = calculation.totals();
            return new DocumentPreview(
                    calculation.lines().stream().map(PreviewLine::from).toList(),
                    calculation.taxTotals().stream()
                            .flatMap(total -> total.subtotals().stream())
                            .map(tax -> new DocumentTax(
                                    tax.type().name(), tax.percent(), tax.taxableAmount(), tax.amount()))
                            .toList(),
                    new InvoiceResponse.Totals(
                            totals.lineExtensionAmount(),
                            totals.taxExclusiveAmount(),
                            totals.taxInclusiveAmount(),
                            totals.payableAmount()));
        }
    }

    public record PreviewLine(
            int lineNumber,

            @Schema(description = "Quantity times unit price, before taxes")
            BigDecimal lineExtension,

            BigDecimal taxAmount) {

        static PreviewLine from(CalculatedLine line) {
            return new PreviewLine(
                    line.number(),
                    line.lineExtensionAmount(),
                    line.taxes().stream()
                            .map(TaxAmount::amount)
                            .reduce(Amounts.round(BigDecimal.ZERO), BigDecimal::add));
        }
    }

    public record DocumentIssuer(
            UUID id,
            String legalName,
            String nit,
            @Schema(nullable = true) String checkDigit) {}

    public record DocumentCustomer(
            PersonType personType,
            IdentificationType identificationType,
            String identificationNumber,
            @Schema(nullable = true) String checkDigit,
            String legalName,
            @Schema(nullable = true) String tradeName,
            List<String> taxLevelCodes,
            InvoiceRequest.CustomerTaxScheme taxScheme,
            @Schema(nullable = true) Address address,
            @Schema(nullable = true) String email,
            @Schema(nullable = true) String phone) {

        static DocumentCustomer from(Party party) {
            return new DocumentCustomer(
                    party.personType(),
                    party.identificationType(),
                    party.identificationNumber(),
                    party.checkDigit(),
                    party.legalName(),
                    party.tradeName(),
                    party.taxLevelCodes(),
                    "01".equals(party.taxSchemeId())
                            ? InvoiceRequest.CustomerTaxScheme.IVA
                            : InvoiceRequest.CustomerTaxScheme.NOT_APPLICABLE,
                    party.address(),
                    party.email(),
                    party.phone());
        }
    }

    public record DocumentPayment(
            InvoiceRequest.PaymentMethod method,
            String meansCode,
            @Schema(nullable = true) LocalDate dueDate) {

        static DocumentPayment from(PaymentInfo payment) {
            return new DocumentPayment(
                    "2".equals(payment.methodId())
                            ? InvoiceRequest.PaymentMethod.CREDIT
                            : InvoiceRequest.PaymentMethod.CASH,
                    payment.meansCode(),
                    payment.dueDate());
        }
    }

    public record DocumentLine(
            int lineNumber,
            @Schema(nullable = true) String itemCode,
            String description,
            BigDecimal quantity,
            String unitCode,
            BigDecimal unitPrice,

            @Schema(description = "Quantity times unit price, before taxes")
            BigDecimal lineExtension,

            List<DocumentLineTax> taxes) {

        static DocumentLine from(DocumentLineEntity line, List<DocumentTaxEntity> taxes) {
            return new DocumentLine(
                    line.lineNumber,
                    line.itemCode,
                    line.description,
                    line.quantity,
                    line.unitCode,
                    line.unitPrice,
                    line.lineExtensionAmount,
                    taxes.stream()
                            .filter(tax -> tax.line == line)
                            .map(tax -> new DocumentLineTax(tax.taxType, tax.percent))
                            .toList());
        }
    }

    public record DocumentLineTax(TaxType type, BigDecimal percent) {}

    public record DocumentTax(String type, BigDecimal percent, BigDecimal taxable, BigDecimal amount) {

        static DocumentTax from(DocumentTaxEntity tax) {
            return new DocumentTax(tax.taxType.name(), tax.percent, tax.taxableAmount, tax.taxAmount);
        }
    }

    public record DocumentNote(
            UUID id,
            String number,
            DocumentStatus status,
            String concept,
            BigDecimal payable,
            OffsetDateTime createdAt) {

        static List<DocumentNote> of(UUID correctedId, DocumentType type) {
            return DocumentEntity.notesFor(correctedId, type).stream()
                    .map(note -> new DocumentNote(
                            note.id,
                            note.fullNumber(),
                            note.status,
                            note.correctionConcept,
                            note.payableAmount,
                            note.createdAt))
                    .toList();
        }
    }

    public record DocumentInvoice(
            UUID id, String number, @Schema(nullable = true) String cufe) {}
}
