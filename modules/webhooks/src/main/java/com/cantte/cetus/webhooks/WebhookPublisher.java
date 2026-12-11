package com.cantte.cetus.webhooks;

import com.cantte.cetus.domain.Ids;
import com.cantte.cetus.domain.model.Environment;
import com.cantte.cetus.jobs.JobQueue;
import com.cantte.cetus.jobs.JobTypes;
import com.cantte.cetus.persistence.entity.DocumentBatchEntity;
import com.cantte.cetus.persistence.entity.DocumentEntity;
import com.cantte.cetus.persistence.entity.WebhookDeliveryEntity;
import com.cantte.cetus.persistence.entity.WebhookEndpointEntity;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.UUID;
import org.hibernate.query.NativeQuery;

/**
 * Records an event of a document or a batch and enqueues one delivery per subscribed endpoint, in the caller's
 * transaction: the event exists if and only if the change it reports was committed.
 */
@ApplicationScoped
public class WebhookPublisher {

    /** What happened to the email delivery a {@code document.*} event reports. */
    public record DeliveryInfo(String status, String recipient, String reason) {}

    private static final String STATUS = "status";

    @Inject
    EntityManager em;

    @Inject
    JobQueue jobs;

    @Inject
    ObjectMapper mapper;

    /** A change of the document's DIAN status; false when it was already published. */
    @Transactional(Transactional.TxType.MANDATORY)
    public boolean publish(WebhookEventType type, DocumentEntity document) {
        return publish(type, document, null);
    }

    /**
     * Publishes the event once per document and type: if it was already published (the same fact reported
     * twice), nothing happens and it answers false.
     */
    @Transactional(Transactional.TxType.MANDATORY)
    public boolean publish(WebhookEventType type, DocumentEntity document, DeliveryInfo delivery) {
        UUID eventId = Ids.newId();
        ObjectNode root = envelope(eventId, type, document.environment);
        ObjectNode data = root.putObject("data");
        data.put("id", document.id.toString());
        data.put("documentType", document.documentType.name());
        data.put("number", document.fullNumber());
        data.put(STATUS, document.status.name());
        data.put("cufe", document.cufe);
        data.put("issueDate", document.issueDate == null ? null : document.issueDate.toString());
        data.put("externalReference", document.externalReference);
        data.put(
                "referencedInvoiceId",
                document.referencedDocumentId == null ? null : document.referencedDocumentId.toString());
        ObjectNode dian = data.putObject("dian");
        dian.put("statusCode", document.dianStatusCode);
        dian.put("statusMessage", document.dianStatusMessage);
        ArrayNode errors = dian.putArray("errors");
        if (document.dianErrors != null) {
            document.dianErrors.forEach(errors::add);
        }
        if (delivery != null) {
            ObjectNode node = data.putObject("delivery");
            node.put(STATUS, delivery.status());
            node.put("recipient", delivery.recipient());
            node.put("reason", delivery.reason());
        }
        return record(eventId, type, document.accountId, document.environment, document.id, null, root);
    }

    /** A batch reached its final status; false when it was already published. */
    @Transactional(Transactional.TxType.MANDATORY)
    public boolean publishBatch(DocumentBatchEntity batch, DocumentBatchEntity.Counts counts) {
        UUID eventId = Ids.newId();
        WebhookEventType type = WebhookEventType.BATCH_COMPLETED;
        ObjectNode root = envelope(eventId, type, batch.environment);
        ObjectNode data = root.putObject("data");
        data.put("id", batch.id.toString());
        data.put("issuerId", batch.issuerId.toString());
        data.put("source", batch.source.name());
        data.put(STATUS, batch.status.name());
        data.put("items", batch.items);
        ObjectNode node = data.putObject("counts");
        node.put("accepted", counts.accepted());
        node.put("rejected", counts.rejected());
        node.put("failed", counts.failed());
        node.put("pending", counts.pending());
        node.put("notCreated", counts.notCreated());
        data.put("stopReason", batch.stopReason);
        data.put("completedAt", batch.completedAt == null ? null : utc(batch.completedAt));
        return record(eventId, type, batch.accountId, batch.environment, null, batch.id, root);
    }

    private ObjectNode envelope(UUID eventId, WebhookEventType type, Environment environment) {
        ObjectNode root = mapper.createObjectNode();
        root.put("id", eventId.toString());
        root.put("type", type.wireName());
        root.put("createdAt", utc(OffsetDateTime.now()));
        root.put("environment", environment.name());
        return root;
    }

    private static String utc(OffsetDateTime at) {
        return at.withOffsetSameInstant(ZoneOffset.UTC).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
    }

    /**
     * Stores the event, about a document or a batch, and enqueues its deliveries. The unique indexes on (document,
     * type) and (batch, type) turn a second report of the same fact into no row, and no delivery.
     */
    private boolean record(
            UUID eventId,
            WebhookEventType type,
            UUID accountId,
            Environment environment,
            UUID documentId,
            UUID batchId,
            ObjectNode payload) {
        String body;
        try {
            body = mapper.writeValueAsString(payload);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot serialize the webhook event", e);
        }
        NativeQuery<?> insert = em.createNativeQuery("""
                        INSERT INTO billing.webhook_events (id, account_id, environment, type, document_id, batch_id, payload)
                        VALUES (:id, :account, :environment, :type, :document, :batch, CAST(:payload AS json))
                        ON CONFLICT DO NOTHING
                        """).unwrap(NativeQuery.class);
        int inserted = insert.setParameter("id", eventId, UUID.class)
                .setParameter("account", accountId, UUID.class)
                .setParameter("environment", environment.name(), String.class)
                .setParameter("type", type.wireName(), String.class)
                .setParameter("document", documentId, UUID.class)
                .setParameter("batch", batchId, UUID.class)
                .setParameter("payload", body, String.class)
                .executeUpdate();
        if (inserted == 0) {
            return false;
        }
        for (WebhookEndpointEntity endpoint :
                WebhookEndpointEntity.listSubscribed(accountId, environment, type.wireName())) {
            WebhookDeliveryEntity created = new WebhookDeliveryEntity();
            created.id = Ids.newId();
            created.eventId = eventId;
            created.endpointId = endpoint.id;
            created.persist();
            jobs.enqueue(JobTypes.DELIVER_WEBHOOK, created.id, accountId);
        }
        return true;
    }
}
