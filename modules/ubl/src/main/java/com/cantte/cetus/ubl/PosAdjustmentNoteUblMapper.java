package com.cantte.cetus.ubl;

import com.cantte.cetus.domain.model.ElectronicCreditNote;
import com.cantte.cetus.ubl.model.Cac;
import com.cantte.cetus.ubl.model.IdentifierType;
import com.cantte.cetus.ubl.model.UblCreditNote;

/**
 * Translates an adjustment note to a POS ticket into UBL: a credit note with its own type and profile that
 * references the ticket by its CUDE and type (section 8.12.1 of the annex of the equivalent document).
 */
public final class PosAdjustmentNoteUblMapper {

    private final CreditNoteUblMapper creditNotes = new CreditNoteUblMapper();

    public UblCreditNote map(ElectronicCreditNote note) {
        UblCreditNote ubl = creditNotes.map(note);
        ubl.customizationId = DianCodes.POS_ADJUSTMENT_NOTE_CUSTOMIZATION;
        ubl.profileId = DianCodes.POS_ADJUSTMENT_NOTE_PROFILE;
        ubl.creditNoteTypeCode = DianCodes.POS_ADJUSTMENT_NOTE_TYPE;
        Cac.DocumentReference ticket = ubl.billingReference.invoiceDocumentReference;
        ticket.uuid = IdentifierType.of(note.reference().cufe()).scheme(null, "CUDE-SHA384");
        ticket.documentTypeCode = DianCodes.POS_TICKET_TYPE;
        return ubl;
    }
}
