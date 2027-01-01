package com.cantte.cetus.domain.model;

import java.util.Objects;

/**
 * Everything needed to build the UBL of an electronic POS ticket (documento equivalente electrónico tiquete de
 * máquina registradora con sistema P.O.S.). The DIAN models it as an invoice with its own type and extensions.
 *
 * @param sale        the sale as an invoice; its unique code is a CUDE, computed with the software PIN
 * @param buyerPoints loyalty points the buyer has; 0 when the seller has no such program
 */
public record ElectronicPosTicket(ElectronicInvoice sale, SoftwareMaker maker, PosRegister register, long buyerPoints) {

    public ElectronicPosTicket {
        Objects.requireNonNull(sale, "sale");
        Objects.requireNonNull(maker, "maker");
        Objects.requireNonNull(register, "register");
    }
}
