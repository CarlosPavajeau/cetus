package com.cantte.cetus.ubl;

import static org.assertj.core.api.Assertions.assertThat;

import com.cantte.cetus.domain.model.BillingReference;
import com.cantte.cetus.domain.model.ElectronicCreditNote;
import com.cantte.cetus.domain.model.ElectronicInvoice;
import com.cantte.cetus.domain.model.PosAdjustmentConcept;
import com.cantte.cetus.signing.Pkcs12Loader;
import com.cantte.cetus.signing.XadesSigner;
import com.cantte.cetus.ubl.model.Ns;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/** The credit adjustment note of the annex "Documento Equivalente Electrónico" 1.0, section 8.12.1. */
class PosAdjustmentNoteUblMapperTest {

    @Test
    void identifiesItselfAsAnAdjustmentNoteToAPosTicket() {
        Element root = document().getDocumentElement();

        assertThat(root.getLocalName()).isEqualTo("CreditNote");
        assertThat(text(root, "CreditNoteTypeCode")).isEqualTo("94");
        assertThat(text(root, "CustomizationID")).isEqualTo("20");
        assertThat(text(root, "ProfileID")).isEqualTo("DIAN 2.1: Nota de ajuste crédito al documento equivalente");
        Element uuid = (Element) root.getElementsByTagNameNS(Ns.CBC, "UUID").item(0);
        assertThat(uuid.getAttribute("schemeName")).isEqualTo("CUDE-SHA384");
        assertThat(uuid.getTextContent()).isEqualTo(note().cude());
    }

    @Test
    void referencesTheTicketByItsCudeAndType() {
        Element reference = (Element) document()
                .getElementsByTagNameNS(Ns.CAC, "InvoiceDocumentReference")
                .item(0);

        List<String> members = new ArrayList<>();
        for (Node node = reference.getFirstChild(); node != null; node = node.getNextSibling()) {
            members.add(node.getLocalName() + "=" + node.getTextContent());
        }
        assertThat(members)
                .containsExactly("ID=POS7", "UUID=" + "c".repeat(96), "IssueDate=2026-10-17", "DocumentTypeCode=20");
        assertThat(((Element) reference.getElementsByTagNameNS(Ns.CBC, "UUID").item(0)).getAttribute("schemeName"))
                .isEqualTo("CUDE-SHA384");
    }

    @Test
    void explainsTheCorrectionWithTheConceptsOfTable166() {
        assertThat(Arrays.stream(PosAdjustmentConcept.values()).map(PosAdjustmentConcept::dianCode))
                .containsExactly("1", "2", "3", "4", "5");

        Element root = document().getDocumentElement();
        Element discrepancy = (Element)
                root.getElementsByTagNameNS(Ns.CAC, "DiscrepancyResponse").item(0);
        assertThat(text(discrepancy, "ReferenceID")).isEqualTo("POS7");
        assertThat(text(discrepancy, "ResponseCode")).isEqualTo("2");
        assertThat(text(discrepancy, "Description")).isEqualTo("Anulación del documento equivalente electrónico");
        assertThat(text(root, "Note")).isEqualTo("El cliente devolvió la compra");
    }

    @Test
    void hasLinesButNoNumberingResolution() {
        Document doc = document();

        assertThat(doc.getElementsByTagNameNS(Ns.CBC, "CreditedQuantity").getLength())
                .isEqualTo(1);
        assertThat(doc.getElementsByTagNameNS(Ns.STS, "InvoiceControl").getLength())
                .isZero();
    }

    private static ElectronicCreditNote note() {
        ElectronicCreditNote sample = CreditNoteUblMapperTest.sampleCreditNote();
        ElectronicInvoice sale = PosTicketUblMapperTest.ticket().sale();
        return new ElectronicCreditNote(
                sample.environment(),
                "NAP",
                sample.number(),
                sample.issueDate(),
                sample.issueTime(),
                sample.currency(),
                sample.supplier(),
                sample.customer(),
                sample.payment(),
                sample.calculation(),
                new BillingReference("POS7", "c".repeat(96), sale.issueDate()),
                PosAdjustmentConcept.CANCELLATION,
                "El cliente devolvió la compra",
                sample.software(),
                sample.cude(),
                sample.qrCode(),
                List.of());
    }

    static Document document() {
        return new UblMarshaller().toDocument(new PosAdjustmentNoteUblMapper().map(note()));
    }

    static Document signed() throws Exception {
        Document doc = document();
        try (var in = PosAdjustmentNoteUblMapperTest.class.getResourceAsStream("/test-signer.p12")) {
            var keys = Pkcs12Loader.load(in.readAllBytes(), "cetus-test".toCharArray());
            new XadesSigner().sign(doc, UblMarshaller.signatureSlot(doc), keys, XadesSigner.SignerRole.SUPPLIER);
        }
        return doc;
    }

    private static String text(Element parent, String name) {
        return parent.getElementsByTagNameNS(Ns.CBC, name).item(0).getTextContent();
    }
}
