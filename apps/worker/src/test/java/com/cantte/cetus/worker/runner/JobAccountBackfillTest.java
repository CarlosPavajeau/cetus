package com.cantte.cetus.worker.runner;

import static org.assertj.core.api.Assertions.assertThat;

import com.cantte.cetus.domain.model.Environment;
import com.cantte.cetus.jobs.JobTypes;
import com.cantte.cetus.persistence.entity.DocumentEntity;
import com.cantte.cetus.persistence.entity.JobEntity;
import com.cantte.cetus.webhooks.WebhookEventType;
import com.cantte.cetus.webhooks.WebhookPublisher;
import com.cantte.cetus.worker.support.WorkerFixtures;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

@QuarkusTest
class JobAccountBackfillTest {

    @Inject
    JobAccountBackfill backfill;

    @Inject
    WorkerFixtures fixtures;

    @Inject
    WebhookPublisher publisher;

    @Test
    void waitingJobsEnqueuedWithoutAnAccountGetTheirs() {
        UUID document = fixtures.invoice();
        UUID account = QuarkusTransaction.requiringNew()
                .call(() -> DocumentEntity.<DocumentEntity>findById(document).accountId);
        fixtures.webhookEndpoint(document, Environment.TEST, "https://hooks.example.com/backfill");
        QuarkusTransaction.requiringNew()
                .run(() -> publisher.publish(WebhookEventType.INVOICE_ACCEPTED, DocumentEntity.findById(document)));
        JobEntity batchDocument = fixtures.pendingJob(JobTypes.PROCESS_BATCH_DOCUMENT, document);
        JobEntity done = fixtures.pendingJob(JobTypes.PROCESS_BATCH_DOCUMENT, document);
        JobEntity single = fixtures.pendingJob(JobTypes.PROCESS_DOCUMENT, document);
        List<UUID> webhooks = webhookJobs(document);
        // As an old worker enqueues them: no account.
        QuarkusTransaction.requiringNew().run(() -> {
            JobEntity.update("accountId = null where id in ?1", webhooks);
            JobEntity.update("status = 'DONE' where id = ?1", done.id);
        });

        assertThat(backfill.backfill()).isGreaterThanOrEqualTo(1 + webhooks.size());

        assertThat(webhooks)
                .isNotEmpty()
                .allSatisfy(id -> assertThat(stored(id).accountId).isEqualTo(account));
        assertThat(stored(batchDocument.id).accountId).isEqualTo(account);
        // Finished jobs, and the types not shared among accounts, are left alone.
        assertThat(stored(done.id).accountId).isNull();
        assertThat(stored(single.id).accountId).isNull();
    }

    private static List<UUID> webhookJobs(UUID document) {
        return QuarkusTransaction.requiringNew()
                .call(() -> JobEntity.<JobEntity>list(
                                "jobType = ?1 and referenceId in (select d.id from WebhookDeliveryEntity d, "
                                        + "WebhookEventEntity e where e.id = d.eventId and e.documentId = ?2)",
                                JobTypes.DELIVER_WEBHOOK,
                                document)
                        .stream()
                        .map(job -> job.id)
                        .toList());
    }

    private static JobEntity stored(UUID id) {
        return QuarkusTransaction.requiringNew().call(() -> JobEntity.findById(id));
    }
}
