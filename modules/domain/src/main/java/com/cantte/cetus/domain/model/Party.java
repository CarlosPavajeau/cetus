package com.cantte.cetus.domain.model;

import java.util.List;

/**
 * Supplier or customer as it appears on the document. Stored as an immutable snapshot.
 *
 * @param checkDigit    verification digit, only for NIT
 * @param taxLevelCodes fiscal responsibilities (e.g. O-13, O-15, R-99-PN)
 * @param taxSchemeId   01 (IVA) or ZZ (not applicable)
 */
public record Party(
        PersonType personType,
        IdentificationType identificationType,
        String identificationNumber,
        String checkDigit,
        String legalName,
        String tradeName,
        List<String> taxLevelCodes,
        String taxSchemeId,
        String taxSchemeName,
        Address address,
        String email,
        String phone) {

    public Party {
        taxLevelCodes = taxLevelCodes == null ? List.of() : List.copyOf(taxLevelCodes);
    }

    /**
     * The unidentified buyer of a POS ticket, as the annex of the equivalent document writes it (rule DEAK). Such a
     * ticket supports no costs or deductible VAT (Res. 000227 de 2025, art. 1.5.1.3.2.4 par. 1).
     */
    public static Party finalConsumer() {
        return new Party(
                PersonType.NATURAL_PERSON,
                IdentificationType.CITIZEN_ID,
                "222222222222",
                null,
                "Consumidor Final",
                null,
                List.of("R-99-PN"),
                "ZZ",
                "No aplica",
                null,
                null,
                null);
    }
}
