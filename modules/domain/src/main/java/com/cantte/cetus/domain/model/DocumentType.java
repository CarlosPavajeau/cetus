package com.cantte.cetus.domain.model;

/** Electronic document types supported by Cetus. */
public enum DocumentType {
    INVOICE("01", "fv"),
    CREDIT_NOTE("91", "nc"),
    DEBIT_NOTE("92", "nd"),
    /** Documento equivalente electrónico tiquete de máquina registradora con sistema P.O.S. */
    POS_TICKET("20", "ds");

    private final String dianCode;
    private final String filePrefix;

    DocumentType(String dianCode, String filePrefix) {
        this.dianCode = dianCode;
        this.filePrefix = filePrefix;
    }

    public String dianCode() {
        return dianCode;
    }

    /** Prefix used in DIAN file names (fv, nc, nd, ds). */
    public String filePrefix() {
        return filePrefix;
    }

    /** The DIAN software the type is issued with. */
    public SoftwarePurpose softwarePurpose() {
        return this == POS_TICKET ? SoftwarePurpose.POS : SoftwarePurpose.INVOICING;
    }
}
