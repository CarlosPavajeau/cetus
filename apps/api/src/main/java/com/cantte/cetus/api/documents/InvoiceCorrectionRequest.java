package com.cantte.cetus.api.documents;

import java.util.UUID;

/** What credit and debit note requests share: the invoice they correct and why. */
public interface InvoiceCorrectionRequest extends CorrectionRequest {

    UUID invoiceId();
}
