package com.cantte.cetus.api.documents;

import static org.assertj.core.api.Assertions.assertThat;

import com.cantte.cetus.api.support.IssuedDocuments;
import com.cantte.cetus.api.support.TwoAccounts;
import com.cantte.cetus.domain.model.DocumentStatus;
import com.cantte.cetus.persistence.entity.DocumentEntity;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import org.junit.jupiter.api.Test;

/** What SynchronousResponseTest cannot reach over HTTP: lost notifications and what a wait leaves behind. */
@QuarkusTest
class DocumentResultsTest {

    @Inject
    DocumentResults results;

    @Test
    void aResultWhoseNotificationWasLostIsFoundOnceConnectedAgain() {
        // An invoice sends no notification, so its result is as silent as one committed while disconnected.
        UUID id = TwoAccounts.create().a().invoiceId();
        QuarkusTransaction.requiringNew()
                .run(() -> DocumentEntity.update("status = ?1 where id = ?2", DocumentStatus.SUBMITTED, id));
        CompletableFuture<Boolean> wait =
                results.await(id, Duration.ofSeconds(30)).subscribeAsCompletionStage();

        results.connected();
        assertThat(wait).isNotDone();

        IssuedDocuments.accept(id);
        results.connected();
        assertThat(wait).isCompletedWithValue(true);
        assertThat(results.waiting()).isZero();
    }

    @Test
    void aWaitThatTimesOutOrIsCancelledIsForgotten() {
        UUID id = UUID.randomUUID();
        assertThat(results.await(id, Duration.ofMillis(50)).await().indefinitely())
                .isFalse();
        assertThat(results.waiting()).isZero();

        CompletableFuture<Boolean> wait =
                results.await(id, Duration.ofSeconds(30)).subscribeAsCompletionStage();
        assertThat(results.waiting()).isOne();
        wait.cancel(true);
        assertThat(results.waiting()).isZero();
    }

    @Test
    void aWaitThatStartsAsAnotherOfTheSameDocumentEndsStillGetsTheResult() throws Exception {
        int lost = 0;
        for (int round = 0; round < 1500; round++) {
            UUID id = UUID.randomUUID();
            CompletableFuture<Boolean> ending =
                    results.await(id, Duration.ofSeconds(30)).subscribeAsCompletionStage();
            CyclicBarrier together = new CyclicBarrier(2);
            Thread end = Thread.ofPlatform().start(() -> {
                meet(together);
                ending.cancel(true);
            });
            meet(together);
            CompletableFuture<Boolean> starting =
                    results.await(id, Duration.ofSeconds(30)).subscribeAsCompletionStage();
            end.join();

            results.received(id.toString());
            if (!starting.isDone()) {
                lost++;
                starting.cancel(true);
            }
        }
        assertThat(lost).isZero();
    }

    private static void meet(CyclicBarrier barrier) {
        try {
            barrier.await();
        } catch (InterruptedException | BrokenBarrierException e) {
            throw new IllegalStateException(e);
        }
    }
}
