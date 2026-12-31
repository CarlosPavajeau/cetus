package com.cantte.cetus.worker.builders;

import com.cantte.cetus.domain.model.DocumentType;
import com.cantte.cetus.domain.model.ElectronicCreditNote;
import com.cantte.cetus.domain.model.PosAdjustmentConcept;
import com.cantte.cetus.ubl.PosAdjustmentNoteUblMapper;
import com.cantte.cetus.ubl.UblMarshaller;
import com.cantte.cetus.worker.support.ProcessingContext;
import com.cantte.cetus.worker.support.ProviderSettings;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

/** Adjustment note that references a POS ticket: CUDE with the PIN of the POS software, no numbering resolution. */
@ApplicationScoped
public class PosAdjustmentNoteDocumentBuilder implements DocumentBuilder {

    private final PosAdjustmentNoteUblMapper mapper = new PosAdjustmentNoteUblMapper();
    private final UblMarshaller marshaller = new UblMarshaller();

    @Inject
    ProviderSettings provider;

    @Override
    public DocumentType type() {
        return DocumentType.POS_ADJUSTMENT_NOTE;
    }

    @Override
    public BuiltDocument build(ProcessingContext ctx, DocumentSecrets secrets) {
        if (ctx.reference() == null || !(ctx.correctionConcept() instanceof PosAdjustmentConcept concept)) {
            throw new IllegalStateException(
                    "Adjustment note " + ctx.documentId() + " has no referenced ticket or concept");
        }
        NoteCodes codes = NoteCodes.of(ctx, secrets.pin());

        ElectronicCreditNote note = new ElectronicCreditNote(
                ctx.environment(),
                ctx.prefix(),
                ctx.number(),
                ctx.issueDate(),
                ctx.issueTime(),
                ctx.currency(),
                ctx.supplier(),
                ctx.customer(),
                ctx.payment(),
                ctx.calculation(),
                ctx.reference(),
                concept,
                ctx.correctionDescription(),
                provider.software(ctx, secrets.pin()),
                codes.cude(),
                codes.qr(),
                ctx.notes());
        return new BuiltDocument(marshaller.toDocument(mapper.map(note)), codes.cude());
    }
}
