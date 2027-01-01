package com.cantte.cetus.domain.model;

/** Correction concepts of an adjustment note to a POS ticket (table 16.6 of the equivalent document's annex). */
public enum PosAdjustmentConcept implements CorrectionConcept {
    PARTIAL_RETURN("1", "Devolución parcial de los bienes y/o no aceptación parcial del servicio"),
    CANCELLATION("2", "Anulación del documento equivalente electrónico"),
    REBATE("3", "Rebaja o descuento parcial o total"),
    PRICE_ADJUSTMENT("4", "Ajuste de precio"),
    OTHER("5", "Otros");

    private final String dianCode;
    private final String dianName;

    PosAdjustmentConcept(String dianCode, String dianName) {
        this.dianCode = dianCode;
        this.dianName = dianName;
    }

    @Override
    public String dianCode() {
        return dianCode;
    }

    @Override
    public String dianName() {
        return dianName;
    }
}
