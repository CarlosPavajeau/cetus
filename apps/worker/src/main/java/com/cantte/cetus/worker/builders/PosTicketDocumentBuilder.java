package com.cantte.cetus.worker.builders;

import com.cantte.cetus.domain.model.DocumentType;
import com.cantte.cetus.domain.model.ElectronicInvoice;
import com.cantte.cetus.domain.model.ElectronicPosTicket;
import com.cantte.cetus.ubl.PosTicketUblMapper;
import com.cantte.cetus.ubl.UblMarshaller;
import com.cantte.cetus.worker.support.ProcessingContext;
import com.cantte.cetus.worker.support.ProviderSettings;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

/**
 * Electronic POS ticket: an invoice identified by a CUDE (POS software PIN), with the extensions of the software
 * maker, the buyer and the cash register.
 */
@ApplicationScoped
public class PosTicketDocumentBuilder implements DocumentBuilder {

    private final PosTicketUblMapper mapper = new PosTicketUblMapper();
    private final UblMarshaller marshaller = new UblMarshaller();

    @Inject
    ProviderSettings provider;

    @Override
    public DocumentType type() {
        return DocumentType.POS_TICKET;
    }

    @Override
    public BuiltDocument build(ProcessingContext ctx, DocumentSecrets secrets) {
        NoteCodes codes = NoteCodes.of(ctx, secrets.pin());
        ElectronicInvoice sale = new ElectronicInvoice(
                ctx.environment(),
                ctx.operationType(),
                ctx.prefix(),
                ctx.number(),
                ctx.issueDate(),
                ctx.issueTime(),
                ctx.dueDate(),
                ctx.currency(),
                ctx.supplier(),
                ctx.customer(),
                ctx.payment(),
                ctx.calculation(),
                ctx.authorization(),
                provider.software(ctx, secrets.pin()),
                codes.cude(),
                codes.qr(),
                ctx.notes());
        ElectronicPosTicket ticket = new ElectronicPosTicket(
                sale,
                provider.maker(ctx.supplier()),
                ctx.pos().register(),
                ctx.pos().buyerPoints());
        return new BuiltDocument(marshaller.toDocument(mapper.map(ticket)), codes.cude());
    }
}
