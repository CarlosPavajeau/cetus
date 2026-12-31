package com.cantte.cetus.api.creditnotes;

import com.cantte.cetus.api.documents.DocumentDrafts;
import com.cantte.cetus.api.invoices.DocumentValidation;
import com.cantte.cetus.api.invoices.DocumentValidation.Finding;
import com.cantte.cetus.api.invoices.DocumentValidation.Severity;
import com.cantte.cetus.api.invoices.InvoicePrevalidation;
import com.cantte.cetus.api.invoices.InvoiceService;
import com.cantte.cetus.domain.DomainException;
import com.cantte.cetus.domain.calc.CalculationResult;
import com.cantte.cetus.domain.calc.InvoiceCalculator;
import com.cantte.cetus.domain.model.CreditNoteConcept;
import com.cantte.cetus.domain.model.DocumentStatus;
import com.cantte.cetus.domain.model.DocumentType;
import com.cantte.cetus.domain.model.Environment;
import com.cantte.cetus.domain.model.LineInput;
import com.cantte.cetus.domain.model.SoftwarePurpose;
import com.cantte.cetus.persistence.entity.DocumentEntity;
import com.cantte.cetus.persistence.entity.DocumentLineEntity;
import com.cantte.cetus.persistence.entity.IssuerEntity;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Creates a credit note against an accepted invoice of the same account and environment. The invoice
 * is locked while the balance is checked, so concurrent notes cannot credit more than it is worth.
 */
@ApplicationScoped
public class CreditNoteService {

    private final InvoiceCalculator calculator = new InvoiceCalculator();

    @Inject
    DocumentDrafts drafts;

    @Inject
    InvoicePrevalidation prevalidation;

    @Transactional(Transactional.TxType.MANDATORY)
    public DocumentEntity create(UUID accountId, Environment environment, CreditNoteRequest request, String rawJson) {
        DocumentEntity invoice = drafts.lockCorrectedInvoice(accountId, environment, request, "credited");
        IssuerEntity issuer =
                IssuerEntity.findForAccount(accountId, invoice.issuerId).orElseThrow();
        drafts.ensureReady(issuer, environment, SoftwarePurpose.INVOICING);

        boolean copied = request.lines() == null || request.lines().isEmpty();
        List<LineInput> lines = lines(request, invoice);
        // A cancellation without lines copies the accepted invoice's, which the DIAN already took.
        CalculationResult calculation = copied ? calculator.recalculate(lines) : calculator.calculate(lines);
        BigDecimal balance = DocumentEntity.creditableBalance(invoice);
        if (calculation.totals().payableAmount().compareTo(balance) > 0) {
            throw new DomainException(
                    "credit_note_exceeds_balance",
                    "The credit note totals " + calculation.totals().payableAmount() + " but only " + balance
                            + " of the invoice is left to credit");
        }

        DocumentEntity note = drafts.draft(accountId, issuer, environment, DocumentType.CREDIT_NOTE, calculation);
        drafts.submitCorrection(note, invoice, request, rawJson);
        return note;
    }

    /**
     * The checks of {@link #create}, every one of them, without locking the invoice, taking a number or storing
     * anything.
     */
    @Transactional(Transactional.TxType.MANDATORY)
    public DocumentValidation validate(UUID accountId, Environment environment, CreditNoteRequest request) {
        List<Finding> findings = new ArrayList<>();
        DocumentEntity invoice =
                InvoicePrevalidation.correctedInvoice(accountId, environment, request, "credited", findings);
        IssuerEntity issuer = invoice == null
                ? null
                : IssuerEntity.findForAccount(accountId, invoice.issuerId).orElseThrow();
        if (issuer != null) {
            prevalidation.readiness(accountId, environment, issuer, DocumentType.CREDIT_NOTE, findings);
        }

        CalculationResult calculation = null;
        if (request.lines() != null && !request.lines().isEmpty()) {
            calculation = InvoicePrevalidation.calculate(InvoiceService.toLines(request.lines()), findings);
        } else if (request.concept() != CreditNoteConcept.CANCELLATION) {
            InvoicePrevalidation.check(findings, "lines", null, () -> lines(request, invoice));
        } else if (invoice != null) {
            try {
                calculation = calculator.recalculate(copiedLines(invoice));
            } catch (DomainException e) {
                findings.add(InvoicePrevalidation.error(e, "lines", null));
            }
        }

        if (calculation != null && invoice != null && invoice.status == DocumentStatus.ACCEPTED) {
            BigDecimal balance = DocumentEntity.creditableBalance(invoice);
            if (calculation.totals().payableAmount().compareTo(balance) > 0) {
                findings.add(Finding.of(
                        "credit_note_exceeds_balance",
                        Severity.ERROR,
                        "The credit note totals " + calculation.totals().payableAmount() + " but only " + balance
                                + " of the invoice is left to credit",
                        "lines",
                        null));
            }
        }
        return DocumentValidation.of(
                issuer == null ? null : issuer.id, InvoicePrevalidation.totals(calculation), findings);
    }

    /** The lines sent, or, for a cancellation without lines, every line of the invoice. */
    private static List<LineInput> lines(CreditNoteRequest request, DocumentEntity invoice) {
        if (request.lines() != null && !request.lines().isEmpty()) {
            return InvoiceService.toLines(request.lines());
        }
        if (request.concept() != CreditNoteConcept.CANCELLATION) {
            throw new DomainException(
                    "credit_note_lines_required",
                    "Send the lines to credit; only a CANCELLATION can leave them out to credit the whole invoice");
        }
        return copiedLines(invoice);
    }

    /** Every line of the invoice, as a cancellation without lines credits them. */
    private static List<LineInput> copiedLines(DocumentEntity invoice) {
        return invoice.lines.stream().map(line -> copy(line, invoice)).toList();
    }

    private static LineInput copy(DocumentLineEntity line, DocumentEntity invoice) {
        List<LineInput.LineTax> taxes = invoice.taxes.stream()
                .filter(tax -> tax.line != null && tax.line.id.equals(line.id))
                .map(tax -> new LineInput.LineTax(tax.taxType, tax.percent))
                .toList();
        return new LineInput(line.itemCode, line.description, line.quantity, line.unitCode, line.unitPrice, taxes);
    }
}
