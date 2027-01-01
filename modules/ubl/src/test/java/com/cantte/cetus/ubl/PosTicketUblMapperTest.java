package com.cantte.cetus.ubl;

import static org.assertj.core.api.Assertions.assertThat;

import com.cantte.cetus.domain.model.ElectronicPosTicket;
import com.cantte.cetus.domain.model.PosRegister;
import com.cantte.cetus.domain.model.SoftwareMaker;
import com.cantte.cetus.signing.Pkcs12Loader;
import com.cantte.cetus.signing.XadesSigner;
import com.cantte.cetus.signing.XmlSupport;
import com.cantte.cetus.ubl.model.Ns;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/** The POS ticket of the annex "Documento Equivalente Electrónico" 1.0, sections 8.2 and 8.2.1. */
class PosTicketUblMapperTest {

    @Test
    void identifiesItselfAsAPosTicketWithACude() {
        Document doc = document();

        assertThat(doc.getDocumentElement().getLocalName()).isEqualTo("Invoice");
        assertThat(text(doc, "InvoiceTypeCode")).isEqualTo("20");
        assertThat(text(doc, "CustomizationID")).isEqualTo("10");
        assertThat(text(doc, "ProfileID")).isEqualTo("DIAN 2.1: Documento Equivalente POS");
        Element uuid = (Element) doc.getElementsByTagNameNS(Ns.CBC, "UUID").item(0);
        assertThat(uuid.getAttribute("schemeName")).isEqualTo("CUDE-SHA384");
        assertThat(uuid.getTextContent()).isEqualTo(ticket().sale().cufe());
    }

    @Test
    void carriesTheMakerTheBuyerAndTheRegister() {
        Document doc = document();

        assertThat(pairs(doc, "FabricanteSoftware", "InformacionDelFabricanteDelSoftware"))
                .containsExactly(
                        "NombreApellido=Ana Ruiz", "RazonSocial=Software POS S.A.S.", "NombreSoftware=Caja Fácil");
        assertThat(pairs(doc, "BeneficiosComprador", "InformacionBeneficiosComprador"))
                .containsExactly(
                        "Codigo=" + ticket().sale().customer().identificationNumber(),
                        "NombresApellidos=" + ticket().sale().customer().legalName(),
                        "Puntos=120");
        assertThat(pairs(doc, "PuntoVenta", "InformacionCajaVenta"))
                .containsExactly(
                        "PlacaCaja=CJ-01",
                        "UbicaciónCaja=Tienda Centro",
                        "Cajero=Luis Peña",
                        "TipoCaja=Principal",
                        "CódigoVenta=V-981",
                        "SubTotal=100000.00");
    }

    @Test
    void theSignatureTakesAnExtensionOfItsOwnAndKeepsTheOthers() throws Exception {
        Document doc = signed();

        List<String> payloads = new ArrayList<>();
        NodeList contents = doc.getElementsByTagNameNS(Ns.EXT, "ExtensionContent");
        for (int i = 0; i < contents.getLength(); i++) {
            assertThat(contents.item(i).getChildNodes().getLength()).isEqualTo(1);
            payloads.add(contents.item(i).getFirstChild().getLocalName());
        }
        assertThat(payloads)
                .containsExactly(
                        "DianExtensions", "FabricanteSoftware", "BeneficiosComprador", "PuntoVenta", "Signature");
    }

    @Test
    void writesTheExtensionsWithoutPrefixAsTheDianDoes() throws Exception {
        String xml = new String(XmlSupport.serialize(signed()), StandardCharsets.UTF_8);

        assertThat(xml)
                .contains("<InformacionCajaVenta><Name>PlacaCaja</Name><Value>CJ-01</Value>")
                .doesNotContain("xmlns=\"\"");
    }

    static ElectronicPosTicket ticket() {
        return new ElectronicPosTicket(
                InvoiceUblMapperTest.sampleInvoice(),
                new SoftwareMaker("Ana Ruiz", "Software POS S.A.S.", "Caja Fácil"),
                new PosRegister("CJ-01", "Tienda Centro", "Luis Peña", "Principal", "V-981"),
                120);
    }

    static Document document() {
        return new UblMarshaller().toDocument(new PosTicketUblMapper().map(ticket()));
    }

    static Document signed() throws Exception {
        Document doc = document();
        try (var in = PosTicketUblMapperTest.class.getResourceAsStream("/test-signer.p12")) {
            var keys = Pkcs12Loader.load(in.readAllBytes(), "cetus-test".toCharArray());
            new XadesSigner().sign(doc, UblMarshaller.signatureSlot(doc), keys, XadesSigner.SignerRole.SUPPLIER);
        }
        return doc;
    }

    private static String text(Document doc, String name) {
        return doc.getElementsByTagNameNS(Ns.CBC, name).item(0).getTextContent();
    }

    private static List<String> pairs(Document doc, String root, String group) {
        Element rootElement =
                (Element) doc.getElementsByTagNameNS(Ns.INVOICE, root).item(0);
        Element groupElement = (Element) rootElement.getFirstChild();
        assertThat(groupElement.getLocalName()).isEqualTo(group);
        NodeList children = groupElement.getChildNodes();
        List<String> pairs = new ArrayList<>();
        for (int i = 0; i < children.getLength(); i += 2) {
            assertThat(children.item(i).getLocalName()).isEqualTo("Name");
            assertThat(children.item(i + 1).getLocalName()).isEqualTo("Value");
            pairs.add(children.item(i).getTextContent() + "="
                    + children.item(i + 1).getTextContent());
        }
        return pairs;
    }
}
