package com.cantte.cetus.ubl;

import com.cantte.cetus.domain.calc.Amounts;
import com.cantte.cetus.domain.model.ElectronicInvoice;
import com.cantte.cetus.domain.model.ElectronicPosTicket;
import com.cantte.cetus.domain.model.Party;
import com.cantte.cetus.domain.model.PosRegister;
import com.cantte.cetus.domain.model.SoftwareMaker;
import com.cantte.cetus.ubl.model.Ext;
import com.cantte.cetus.ubl.model.IdentifierType;
import com.cantte.cetus.ubl.model.UblInvoice;

/**
 * Translates an electronic POS ticket into UBL: an invoice with its own type, profile and CUDE, plus the
 * extensions of the software maker, the buyer and the cash register (sections 8.2 and 8.2.1 of the annex of the
 * equivalent document).
 */
public final class PosTicketUblMapper {

    private final InvoiceUblMapper invoices = new InvoiceUblMapper();

    public UblInvoice map(ElectronicPosTicket ticket) {
        ElectronicInvoice sale = ticket.sale();
        UblInvoice ubl = invoices.map(sale);
        ubl.profileId = DianCodes.POS_TICKET_PROFILE;
        ubl.invoiceTypeCode = DianCodes.POS_TICKET_TYPE;
        ubl.uuid = IdentifierType.of(sale.cufe()).scheme(sale.environment().dianCode(), "CUDE-SHA384");
        ubl.ublExtensions.extensions.add(Ext.UblExtension.of(maker(ticket.maker())));
        ubl.ublExtensions.extensions.add(Ext.UblExtension.of(buyer(sale.customer(), ticket.buyerPoints())));
        ubl.ublExtensions.extensions.add(Ext.UblExtension.of(register(ticket.register(), sale)));
        return ubl;
    }

    private static Object maker(SoftwareMaker maker) {
        return new NameValueExtension("FabricanteSoftware", "InformacionDelFabricanteDelSoftware")
                .add("NombreApellido", maker.personName())
                .add("RazonSocial", maker.legalName())
                .add("NombreSoftware", maker.softwareName())
                .element();
    }

    /**
     * The annex tables spell it "VeneficiosComprador", a typo: the DIAN's sample document, which prevails, reads
     * "BeneficiosComprador".
     */
    private static Object buyer(Party customer, long points) {
        return new NameValueExtension("BeneficiosComprador", "InformacionBeneficiosComprador")
                .add("Codigo", customer.identificationNumber())
                .add("NombresApellidos", customer.legalName())
                .add("Puntos", Long.toString(points))
                .element();
    }

    private static Object register(PosRegister register, ElectronicInvoice sale) {
        return new NameValueExtension("PuntoVenta", "InformacionCajaVenta")
                .add("PlacaCaja", register.plate())
                .add("UbicaciónCaja", register.location())
                .add("Cajero", register.cashier())
                .add("TipoCaja", register.type())
                .add("CódigoVenta", register.saleCode())
                .add("SubTotal", Amounts.format(sale.calculation().totals().lineExtensionAmount()))
                .element();
    }
}
