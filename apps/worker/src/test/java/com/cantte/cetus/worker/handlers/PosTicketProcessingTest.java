package com.cantte.cetus.worker.handlers;

import static org.assertj.core.api.Assertions.assertThat;

import com.cantte.cetus.aws.DocumentStorage;
import com.cantte.cetus.domain.dian.Cufe;
import com.cantte.cetus.domain.model.DocumentStatus;
import com.cantte.cetus.domain.model.Environment;
import com.cantte.cetus.domain.model.SoftwarePurpose;
import com.cantte.cetus.persistence.entity.DocumentArtifactEntity;
import com.cantte.cetus.persistence.entity.DocumentArtifactEntity.Kind;
import com.cantte.cetus.persistence.entity.DocumentDeliveryEntity;
import com.cantte.cetus.persistence.entity.DocumentEntity;
import com.cantte.cetus.persistence.entity.SoftwareCredentialEntity;
import com.cantte.cetus.persistence.entity.WebhookEventEntity;
import com.cantte.cetus.signing.XmlSupport;
import com.cantte.cetus.worker.support.FakeDian;
import com.cantte.cetus.worker.support.FakeDian.Reply;
import com.cantte.cetus.worker.support.FakeDianResource;
import com.cantte.cetus.worker.support.FakeResend;
import com.cantte.cetus.worker.support.FakeResendResource;
import com.cantte.cetus.worker.support.SandboxCredentials;
import com.cantte.cetus.worker.support.WorkerFixtures;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.w3c.dom.Document;

/** POS tickets through the worker pipeline. */
@QuarkusTest
@QuarkusTestResource(FakeDianResource.class)
@QuarkusTestResource(FakeResendResource.class)
class PosTicketProcessingTest {

    @Inject
    ProcessDocumentHandler handler;

    @Inject
    DeliverDocumentHandler delivery;

    @Inject
    FakeDian dian;

    @Inject
    FakeResend resend;

    @Inject
    WorkerFixtures fixtures;

    @Inject
    DocumentStorage storage;

    @Inject
    SandboxCredentials sandbox;

    @BeforeEach
    void reset() {
        dian.reset();
        resend.reset();
    }

    @Test
    void aSandboxTicketIsAcceptedWithACudeAndItsOwnEvent() {
        UUID id = fixtures.sandboxPosTicket(null);
        fixtures.webhookEndpoint(id, Environment.SANDBOX, "http://localhost:4000/hooks");

        handler.handle(fixtures.job(id, 1));

        DocumentEntity doc = document(id);
        assertThat(doc.status).isEqualTo(DocumentStatus.ACCEPTED);
        assertThat(doc.cufe).isEqualTo(cude(doc, sandbox.secrets(doc.issuerId).pin()));
        assertThat(dian.operations()).isEmpty();
        String response = new String(storage.get(artifact(id, Kind.DIAN_RESPONSE).s3Key), StandardCharsets.UTF_8);
        assertThat(response)
                .contains("El Documento equivalente electrónico POS-" + doc.number + ", ha sido autorizado.");
        DocumentArtifactEntity signed = artifact(id, Kind.SIGNED_XML);
        assertThat(signed.s3Key).contains("/ds0900123456");
        assertThat(artifact(id, Kind.ZIP).s3Key).contains("z0900123456");
        Document xml = XmlSupport.parse(storage.get(signed.s3Key));
        assertThat(text(xml, "InvoiceTypeCode")).isEqualTo("20");
        assertThat(text(xml, "UUID")).isEqualTo(doc.cufe);
        assertThat(new String(storage.get(signed.s3Key), StandardCharsets.UTF_8))
                .contains("CUDE-SHA384", "InformacionDelFabricanteDelSoftware", "CAJA-001", "222222222222");
        List<WebhookEventEntity> events =
                QuarkusTransaction.requiringNew().call(() -> WebhookEventEntity.list("documentId", id));
        assertThat(events).singleElement().satisfies(event -> {
            assertThat(event.type).isEqualTo("pos_ticket.accepted");
            assertThat(event.payload).contains("\"documentType\":\"POS_TICKET\"", doc.cufe);
        });
    }

    @Test
    void aTicketUsesThePosSoftwareAndNotTheInvoicingOne() {
        dian.reply("SendBillSync", Reply.fixture("send-bill-sync-accepted.xml"));
        UUID id = fixtures.posTicket();

        handler.handle(fixtures.job(id, 1));

        DocumentEntity doc = document(id);
        assertThat(doc.status).isEqualTo(DocumentStatus.ACCEPTED);
        assertThat(doc.cufe).isEqualTo(cude(doc, "54321"));
        String xml = new String(storage.get(artifact(id, Kind.SIGNED_XML).s3Key), StandardCharsets.UTF_8);
        assertThat(xml).contains(softwareId(doc.issuerId, SoftwarePurpose.POS));
        assertThat(xml).doesNotContain(softwareId(doc.issuerId, SoftwarePurpose.INVOICING));
    }

    @Test
    void aSandboxAdjustmentNoteReferencesItsTicketAndPublishesItsOwnEvent() {
        UUID ticketId = fixtures.sandboxPosTicket(null);
        UUID id = fixtures.posAdjustmentNote(ticketId);
        fixtures.webhookEndpoint(id, Environment.SANDBOX, "http://localhost:4000/hooks");

        handler.handle(fixtures.job(id, 1));

        DocumentEntity doc = document(id);
        DocumentEntity ticket = document(ticketId);
        assertThat(doc.status).isEqualTo(DocumentStatus.ACCEPTED);
        assertThat(doc.cufe).isEqualTo(cude(doc, sandbox.secrets(doc.issuerId).pin()));
        assertThat(new String(storage.get(artifact(id, Kind.DIAN_RESPONSE).s3Key), StandardCharsets.UTF_8))
                .contains("La Nota de ajuste al documento equivalente electrónico NAP-" + doc.number
                        + ", ha sido autorizada.");
        DocumentArtifactEntity signed = artifact(id, Kind.SIGNED_XML);
        assertThat(signed.s3Key).contains("/ncs0900123456");
        Document xml = XmlSupport.parse(storage.get(signed.s3Key));
        assertThat(text(xml, "CreditNoteTypeCode")).isEqualTo("94");
        assertThat(text(xml, "DocumentTypeCode")).isEqualTo("20");
        assertThat(new String(storage.get(signed.s3Key), StandardCharsets.UTF_8))
                .contains(ticket.cufe);
        List<WebhookEventEntity> events =
                QuarkusTransaction.requiringNew().call(() -> WebhookEventEntity.list("documentId", id));
        assertThat(events).singleElement().satisfies(event -> {
            assertThat(event.type).isEqualTo("pos_adjustment_note.accepted");
            assertThat(event.payload).contains("\"documentType\":\"POS_ADJUSTMENT_NOTE\"", ticketId.toString());
        });
    }

    @Test
    void anAdjustmentNoteUsesThePosSoftware() {
        dian.reply("SendBillSync", Reply.fixture("send-bill-sync-accepted.xml"));
        UUID id = fixtures.posAdjustmentNote(fixtures.posTicket());

        handler.handle(fixtures.job(id, 1));

        DocumentEntity doc = document(id);
        assertThat(doc.status).isEqualTo(DocumentStatus.ACCEPTED);
        assertThat(doc.cufe).isEqualTo(cude(doc, "54321"));
        assertThat(new String(storage.get(artifact(id, Kind.SIGNED_XML).s3Key), StandardCharsets.UTF_8))
                .contains(softwareId(doc.issuerId, SoftwarePurpose.POS));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aPosDocumentWithoutACustomerEmailFinishesWithoutSendingOne(boolean adjustmentNote) {
        dian.reply("SendBillSync", Reply.fixture("send-bill-sync-accepted.xml"));
        UUID ticketId = fixtures.posTicket();
        UUID id = adjustmentNote ? fixtures.posAdjustmentNote(ticketId) : ticketId;
        handler.handle(fixtures.job(id, 1));
        // Only production emails the customer.
        QuarkusTransaction.requiringNew()
                .run(() -> DocumentEntity.update("environment = ?1 where id = ?2", Environment.LIVE, id));

        fixtures.webhookEndpoint(id, Environment.LIVE, "http://localhost:4000/hooks");
        delivery.handle(fixtures.job(id, 1));

        assertThat(document(id).status).isEqualTo(DocumentStatus.ACCEPTED);
        List<DocumentDeliveryEntity> deliveries =
                QuarkusTransaction.requiringNew().call(() -> DocumentDeliveryEntity.list("documentId", id));
        assertThat(deliveries)
                .singleElement()
                .satisfies(skipped -> assertThat(skipped.status).isEqualTo(DocumentDeliveryEntity.Status.SKIPPED));
        // Most sales are to a final consumer: an event per ticket would only be noise.
        List<WebhookEventEntity> events =
                QuarkusTransaction.requiringNew().call(() -> WebhookEventEntity.list("documentId", id));
        assertThat(events).noneSatisfy(event -> assertThat(event.type).isEqualTo("document.delivery_failed"));
    }

    @Test
    void anIdentifiedBuyerGetsTheTicketByEmail() {
        UUID id = fixtures.sandboxPosTicket("carlos@cliente.test");
        fixtures.contacts(document(id).accountId, "tecnico@cuenta.test", null, null);
        handler.handle(fixtures.job(id, 1));

        delivery.handle(fixtures.job(id, 1));

        List<DocumentDeliveryEntity> deliveries =
                QuarkusTransaction.requiringNew().call(() -> DocumentDeliveryEntity.list("documentId", id));
        assertThat(deliveries)
                .singleElement()
                .satisfies(sent -> assertThat(sent.status).isEqualTo(DocumentDeliveryEntity.Status.SENT));
    }

    private static String cude(DocumentEntity doc, String pin) {
        return Cufe.compute(new Cufe.Input(
                doc.fullNumber(),
                doc.issueDate,
                doc.issueTime,
                WorkerFixtures.calculation(),
                "900123456",
                doc.customer.identificationNumber(),
                pin,
                doc.environment));
    }

    private static String softwareId(UUID issuerId, SoftwarePurpose purpose) {
        return QuarkusTransaction.requiringNew()
                .call(() ->
                        SoftwareCredentialEntity.findActive(issuerId, purpose).orElseThrow().softwareId);
    }

    private static String text(Document xml, String name) {
        return xml.getElementsByTagNameNS("*", name).item(0).getTextContent();
    }

    private static DocumentEntity document(UUID id) {
        return QuarkusTransaction.requiringNew().call(() -> DocumentEntity.findById(id));
    }

    private static DocumentArtifactEntity artifact(UUID id, Kind kind) {
        return QuarkusTransaction.requiringNew()
                .call(() -> DocumentArtifactEntity.<DocumentArtifactEntity>find(
                                "documentId = ?1 and kind = ?2", id, kind)
                        .singleResult());
    }
}
