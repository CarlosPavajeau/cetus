package com.cantte.cetus.domain.model;

/** Electronic document types supported by Cetus. */
public enum DocumentType {
    INVOICE("01", "fv"),
    CREDIT_NOTE("91", "nc"),
    DEBIT_NOTE("92", "nd"),
    /** Documento equivalente electrónico tiquete de máquina registradora con sistema P.O.S. */
    POS_TICKET("20", "ds"),
    /** Nota de ajuste crédito of a POS ticket, its credit note. */
    POS_ADJUSTMENT_NOTE("94", "ncs");

    private final String dianCode;
    private final String filePrefix;

    DocumentType(String dianCode, String filePrefix) {
        this.dianCode = dianCode;
        this.filePrefix = filePrefix;
    }

    public String dianCode() {
        return dianCode;
    }

    /** Prefix used in DIAN file names (fv, nc, nd, ds, ncs). */
    public String filePrefix() {
        return filePrefix;
    }

    /**
     * Whether the type takes money off a sale: the credit note of an invoice and the adjustment note of a ticket. An
     * account can always correct what it issued, so running out of credits never refuses one.
     */
    public boolean credits() {
        return this == CREDIT_NOTE || this == POS_ADJUSTMENT_NOTE;
    }

    /** The DIAN software the type is issued with. */
    public SoftwarePurpose softwarePurpose() {
        return switch (this) {
            case INVOICE, CREDIT_NOTE, DEBIT_NOTE -> SoftwarePurpose.INVOICING;
            case POS_TICKET, POS_ADJUSTMENT_NOTE -> SoftwarePurpose.POS;
        };
    }
}
