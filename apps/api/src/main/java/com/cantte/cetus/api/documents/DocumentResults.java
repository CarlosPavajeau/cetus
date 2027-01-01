package com.cantte.cetus.api.documents;

import com.cantte.cetus.api.replicas.ReplicaChannel;
import com.cantte.cetus.domain.model.DocumentStatus;
import com.cantte.cetus.persistence.entity.DocumentEntity;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.smallrye.mutiny.Uni;
import io.smallrye.mutiny.subscription.UniEmitter;
import jakarta.enterprise.context.ApplicationScoped;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Waits for the final status of a POS document without holding a thread or a connection: the documents table
 * NOTIFYs {@value #CHANNEL} with its ID (migration V69), on whichever replica the request waits.
 */
@ApplicationScoped
public class DocumentResults implements ReplicaChannel {

    static final String CHANNEL = "billing_document_results";

    private static final List<DocumentStatus> FINAL = Arrays.stream(DocumentStatus.values())
            .filter(DocumentStatus::isFinal)
            .toList();

    private final Map<UUID, Set<UniEmitter<? super Boolean>>> waiting = new ConcurrentHashMap<>();

    /**
     * Whether the document got its final status within {@code timeout}. Subscribe from a thread that may block: it
     * reads the document once already listening for it, so a result that came before is not missed.
     */
    public Uni<Boolean> await(UUID documentId, Duration timeout) {
        return Uni.createFrom()
                .<Boolean>emitter(emitter -> {
                    // Added inside compute: a set just emptied by another wait is dropped, and no one would tell it.
                    waiting.compute(documentId, (id, emitters) -> {
                        Set<UniEmitter<? super Boolean>> joined =
                                emitters == null ? ConcurrentHashMap.newKeySet() : emitters;
                        joined.add(emitter);
                        return joined;
                    });
                    emitter.onTermination(() -> forget(documentId, emitter));
                    complete(List.of(documentId));
                })
                .ifNoItem()
                .after(timeout)
                .recoverWithItem(false);
    }

    @Override
    public String channel() {
        return CHANNEL;
    }

    @Override
    public void received(String payload) {
        finished(UUID.fromString(payload));
    }

    /** Results committed while no one was listening are looked up once. */
    @Override
    public void connected() {
        complete(List.copyOf(waiting.keySet()));
    }

    private void complete(List<UUID> documentIds) {
        if (documentIds.isEmpty()) {
            return;
        }
        QuarkusTransaction.requiringNew()
                .call(() -> DocumentEntity.getEntityManager()
                        .createQuery(
                                "SELECT d.id FROM DocumentEntity d WHERE d.id IN :ids AND d.status IN :final",
                                UUID.class)
                        .setParameter("ids", documentIds)
                        .setParameter("final", FINAL)
                        .getResultList())
                .forEach(this::finished);
    }

    private void finished(UUID documentId) {
        Set<UniEmitter<? super Boolean>> emitters = waiting.remove(documentId);
        if (emitters != null) {
            emitters.forEach(emitter -> emitter.complete(true));
        }
    }

    private void forget(UUID documentId, UniEmitter<? super Boolean> emitter) {
        waiting.computeIfPresent(documentId, (id, emitters) -> {
            emitters.remove(emitter);
            return emitters.isEmpty() ? null : emitters;
        });
    }

    int waiting() {
        return waiting.size();
    }
}
