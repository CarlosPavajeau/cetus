package com.cantte.cetus.api.pos;

import com.cantte.cetus.api.creditnotes.CreditNoteService;
import com.cantte.cetus.api.documents.DocumentDrafts;
import com.cantte.cetus.api.invoices.InvoiceService;
import com.cantte.cetus.domain.DomainException;
import com.cantte.cetus.domain.calc.CalculationResult;
import com.cantte.cetus.domain.calc.InvoiceCalculator;
import com.cantte.cetus.domain.model.DocumentType;
import com.cantte.cetus.domain.model.Environment;
import com.cantte.cetus.domain.model.PosAdjustmentConcept;
import com.cantte.cetus.domain.model.SoftwarePurpose;
import com.cantte.cetus.persistence.entity.DocumentEntity;
import com.cantte.cetus.persistence.entity.IssuerEntity;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import java.math.BigDecimal;
import java.util.UUID;

/**
 * Turns an adjustment note request into a numbered, persisted document that references its POS ticket. The ticket stays
 * locked until the transaction ends, so concurrent notes cannot credit more than its total.
 */
@ApplicationScoped
public class PosAdjustmentNoteService {

    private final InvoiceCalculator calculator = new InvoiceCalculator();

    @Inject
    DocumentDrafts drafts;

    @Transactional(Transactional.TxType.MANDATORY)
    public DocumentEntity create(
            UUID accountId, Environment environment, PosAdjustmentNoteRequest request, String rawJson) {
        DocumentEntity ticket = drafts.lockCorrectedTicket(accountId, environment, request.posTicketId());
        IssuerEntity issuer =
                IssuerEntity.findForAccount(accountId, ticket.issuerId).orElseThrow();
        drafts.ensureReady(issuer, environment, SoftwarePurpose.POS);

        CalculationResult calculation = calculate(request, ticket);
        BigDecimal balance = DocumentEntity.creditableBalance(ticket);
        if (calculation.totals().payableAmount().compareTo(balance) > 0) {
            throw new DomainException(
                    "adjustment_note_exceeds_balance",
                    "The adjustment note totals " + calculation.totals().payableAmount() + " but only " + balance
                            + " of the POS ticket is left to credit");
        }

        DocumentEntity note =
                drafts.draft(accountId, issuer, environment, DocumentType.POS_ADJUSTMENT_NOTE, calculation);
        drafts.submitCorrection(note, ticket, request, rawJson);
        return note;
    }

    /** The lines sent, or, for a cancellation without lines, the ticket's, which the DIAN already took. */
    private CalculationResult calculate(PosAdjustmentNoteRequest request, DocumentEntity ticket) {
        if (request.lines() != null && !request.lines().isEmpty()) {
            return calculator.calculate(InvoiceService.toLines(request.lines()));
        }
        if (request.concept() != PosAdjustmentConcept.CANCELLATION) {
            throw new DomainException(
                    "adjustment_note_lines_required",
                    "Send the lines to credit; only a CANCELLATION can leave them out to credit the whole ticket");
        }
        return calculator.recalculate(CreditNoteService.copiedLines(ticket));
    }
}
