package com.cantte.cetus.api.documents;

import com.cantte.cetus.domain.model.DocumentType;
import com.cantte.cetus.domain.model.Environment;
import com.cantte.cetus.persistence.entity.DocumentEntity;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.smallrye.mutiny.Uni;
import io.smallrye.mutiny.infrastructure.Infrastructure;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.core.Response;
import java.time.Duration;
import java.util.UUID;
import java.util.function.Function;

/**
 * Creates a document under its Idempotency-Key and, when the client asks to wait, answers with its result: 200 with
 * the document once it is final, or the 202 of any creation if the time runs out first. The document is committed
 * before the wait, so a client that gives up loses nothing and its retry waits for the same one.
 */
@ApplicationScoped
public class SynchronousCreation {

    /** The values of {@code wait}: whole seconds, from 1 to 30. A string, so that anything else is a 400. */
    public static final String SECONDS = "[1-9]|[12][0-9]|30";

    private static final Duration[] BUCKETS = {
        Duration.ofSeconds(1),
        Duration.ofSeconds(2),
        Duration.ofSeconds(3),
        Duration.ofSeconds(5),
        Duration.ofSeconds(10),
        Duration.ofSeconds(20),
        Duration.ofSeconds(30)
    };

    @Inject
    IdempotentCreation idempotentCreation;

    @Inject
    DocumentResults results;

    @Inject
    ObjectMapper mapper;

    @Inject
    MeterRegistry meters;

    /**
     * Must be called outside a transaction, which would stay open during the wait.
     *
     * @param seconds how long to wait, or null to answer at once
     * @param create what {@link IdempotentCreation#accept} takes
     * @param view the document as the creation answers it
     */
    public Uni<Response> accept(
            String seconds,
            UUID accountId,
            Environment environment,
            DocumentType type,
            String idempotencyKey,
            Object request,
            Function<String, Object> create,
            Function<DocumentEntity, Object> view) {
        long start = System.nanoTime();
        Response accepted = QuarkusTransaction.requiringNew()
                .call(() -> idempotentCreation.accept(accountId, environment, idempotencyKey, request, create));
        if (seconds == null || accepted.getStatus() != Response.Status.ACCEPTED.getStatusCode()) {
            return Uni.createFrom().item(accepted);
        }
        UUID id = documentId(accepted);
        return results.await(id, Duration.ofSeconds(Long.parseLong(seconds)))
                .emitOn(Infrastructure.getDefaultWorkerPool())
                .map(ignored -> QuarkusTransaction.requiringNew().call(() -> {
                    DocumentEntity document = DocumentEntity.findForAccount(accountId, id, environment)
                            .orElseThrow();
                    boolean done = document.status.isFinal();
                    waited(type, done, start);
                    return Response.fromResponse(accepted)
                            .status(done ? Response.Status.OK : Response.Status.ACCEPTED)
                            .entity(view.apply(document))
                            .build();
                }));
    }

    /** A creation answers its response record and a replay the stored JSON: both carry the document's ID. */
    private UUID documentId(Response accepted) {
        try {
            String json = accepted.getEntity() instanceof String stored
                    ? stored
                    : mapper.writeValueAsString(accepted.getEntity());
            return UUID.fromString(mapper.readTree(json).required("id").textValue());
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("The creation answered no document", e);
        }
    }

    private void waited(DocumentType type, boolean done, long start) {
        Timer.builder("cetus.documents.wait.duration")
                .tag("document.type", type.name())
                .tag("outcome", done ? "result" : "timeout")
                .serviceLevelObjectives(BUCKETS)
                .register(meters)
                .record(Duration.ofNanos(System.nanoTime() - start));
    }
}
