package com.cantte.cetus.api.pos;

import com.cantte.cetus.api.documents.DocumentDrafts;
import com.cantte.cetus.api.invoices.InvoiceService;
import com.cantte.cetus.domain.calc.CalculationResult;
import com.cantte.cetus.domain.calc.InvoiceCalculator;
import com.cantte.cetus.domain.model.DocumentType;
import com.cantte.cetus.domain.model.Environment;
import com.cantte.cetus.domain.model.Party;
import com.cantte.cetus.domain.model.PosRegister;
import com.cantte.cetus.domain.model.PosSale;
import com.cantte.cetus.domain.model.SoftwarePurpose;
import com.cantte.cetus.persistence.entity.DocumentEntity;
import com.cantte.cetus.persistence.entity.IssuerEntity;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import java.util.List;
import java.util.UUID;

/** Creates a POS ticket the way {@link InvoiceService} creates an invoice, with the issuer's POS software. */
@ApplicationScoped
public class PosTicketService {

    private final InvoiceCalculator calculator = new InvoiceCalculator();

    @Inject
    DocumentDrafts drafts;

    @Transactional(Transactional.TxType.MANDATORY)
    public DocumentEntity create(UUID accountId, Environment environment, PosTicketRequest request, String rawJson) {
        IssuerEntity issuer = InvoiceService.resolveIssuer(accountId, environment, request.issuerId());
        drafts.ensureReady(issuer, environment, SoftwarePurpose.POS);

        String currency = InvoiceService.currency(request.currency());
        CalculationResult calculation = calculator.calculate(InvoiceService.toLines(request.lines()));
        DocumentEntity doc = drafts.draft(accountId, issuer, environment, DocumentType.POS_TICKET, calculation);
        doc.dueDate = request.payment().dueDate();
        doc.currency = currency;
        doc.customer = request.customer() == null ? Party.finalConsumer() : InvoiceService.toParty(request.customer());
        doc.payment = InvoiceService.toPayment(request.payment());
        doc.pos = sale(request);
        doc.notes = request.notes() == null ? List.of() : List.copyOf(request.notes());
        doc.requestPayload = rawJson;
        doc.externalReference = request.externalReference();
        drafts.submit(doc);
        return doc;
    }

    private static PosSale sale(PosTicketRequest request) {
        PosTicketRequest.Register register = request.register();
        return new PosSale(
                new PosRegister(
                        register.plate(),
                        register.location(),
                        register.cashier(),
                        register.type() == null ? "Caja" : register.type(),
                        register.saleCode()),
                request.buyerPoints() == null ? 0 : request.buyerPoints());
    }
}
