package com.cantte.cetus.worker.runner;

import static org.assertj.core.api.Assertions.assertThat;

import com.cantte.cetus.domain.Ids;
import com.cantte.cetus.domain.model.DocumentStatus;
import com.cantte.cetus.jobs.JobTypes;
import com.cantte.cetus.persistence.entity.DocumentEntity;
import com.cantte.cetus.persistence.entity.JobEntity;
import com.cantte.cetus.worker.support.FakeDian;
import com.cantte.cetus.worker.support.FakeDian.Reply;
import com.cantte.cetus.worker.support.FakeDianResource;
import com.cantte.cetus.worker.support.WorkerFixtures;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

@QuarkusTest
@QuarkusTestResource(FakeDianResource.class)
class JobRunnerTest {

    @Inject
    JobRunner runner;

    @Inject
    FakeDian dian;

    @Inject
    WorkerFixtures fixtures;

    @Inject
    ScriptedJobHandler handler;

    @BeforeEach
    void reset() {
        dian.reset();
        // The runner claims every ready job in the shared database, and other classes leave theirs pending:
        // dozens of deliveries ahead of a test's own would hold its type's slots.
        QuarkusTransaction.requiringNew().run(() -> JobEntity.delete("status", "PENDING"));
    }

    @Test
    void aFailedAttemptIsRetriedAndTheDocumentKeepsProcessing() {
        dian.reply("SendBillSync", Reply.dropConnection());
        UUID id = fixtures.invoice();
        JobEntity job = fixtures.job(id, 1);

        runner.run(job);

        assertThat(job(job.id).status).isEqualTo("PENDING");
        assertThat(document(id).status).isEqualTo(DocumentStatus.PROCESSING);
    }

    @Test
    void aDeadJobLeavesTheDocumentFailed() {
        dian.reply("SendBillSync", Reply.dropConnection());
        UUID id = fixtures.invoice();
        JobEntity job = fixtures.job(id, 10);

        runner.run(job);

        assertThat(job(job.id).status).isEqualTo("DEAD");
        DocumentEntity doc = document(id);
        assertThat(doc.status).isEqualTo(DocumentStatus.FAILED);
        assertThat(doc.dianStatusMessage).startsWith("Gave up after 10 attempts: DianTransportException");
    }

    @Test
    void runsSeveralJobsAtOnceUpToTheirTypesLimit() {
        // Six answers of 700 ms: 4.2 s one after the other, 0.7 s all at once, and 1.4 s three at a time,
        // the limit of PROCESS_DOCUMENT in tests.
        List<UUID> documents = slowDocuments(6);
        long started = System.nanoTime();

        runner.wake();

        await(() -> documents.stream().allMatch(id -> document(id).status == DocumentStatus.ACCEPTED));
        assertThat(Duration.ofNanos(System.nanoTime() - started))
                .isGreaterThanOrEqualTo(Duration.ofMillis(1400))
                .isLessThan(Duration.ofMillis(2500));
        await(runner::idle);
    }

    @Test
    void aTypeAtItsLimitLeavesTheOtherSlotsToTheRest() {
        List<UUID> documents = slowDocuments(6);
        // A delivery of a document that is not accepted yet: the handler has nothing to do and returns.
        JobEntity delivery = fixtures.pendingJob(JobTypes.DELIVER_DOCUMENT, fixtures.invoice());

        runner.wake();

        await(() -> "DONE".equals(job(delivery.id).status));
        assertThat(documents).anyMatch(id -> document(id).status != DocumentStatus.ACCEPTED);
        await(() -> documents.stream().allMatch(id -> document(id).status == DocumentStatus.ACCEPTED));
        await(runner::idle);
    }

    @Test
    void whileListeningAPollAfterAnEmptyClaimWaitsForTheNextDueJob() {
        runner.listening(() -> true);
        try {
            runner.wake();
            await(runner::idle);
            UUID reference = Ids.newId();
            UUID job = scripted(reference, Duration.ofSeconds(60));
            // Nothing due: polls wait for this job, 60 s away, up to cetus.jobs.idle-poll-max.
            runner.wake();
            // Due now, as a job that did not NOTIFY (a retry) becomes due.
            dueNow(job);

            runner.poll();

            assertThat(handler.runs(reference)).isZero();
            assertThat(job(job).status).isEqualTo("PENDING");
            runner.wake();
            await(() -> handler.runs(reference) == 1);
        } finally {
            runner.listening(() -> false);
        }
    }

    @Test
    void withoutListeningEveryPollClaims() {
        runner.wake();
        await(runner::idle);
        UUID reference = Ids.newId();
        UUID job = scripted(reference, Duration.ofSeconds(60));
        runner.wake();
        dueNow(job);

        runner.poll();

        await(() -> handler.runs(reference) == 1);
    }

    /** A pending scripted job due in {@code in}. */
    private static UUID scripted(UUID reference, Duration in) {
        return QuarkusTransaction.requiringNew().call(() -> {
            JobEntity job = new JobEntity();
            job.id = Ids.newId();
            job.jobType = ScriptedJobHandler.TYPE;
            job.referenceId = reference;
            job.runAt = OffsetDateTime.now().plus(in);
            job.updatedAt = OffsetDateTime.now();
            job.persist();
            return job.id;
        });
    }

    private static void dueNow(UUID job) {
        QuarkusTransaction.requiringNew()
                .run(() -> JobEntity.update("runAt = ?1 where id = ?2", OffsetDateTime.now(), job));
    }

    /** Invoices with a pending job each, whose SendBillSync answers after 700 ms. */
    private List<UUID> slowDocuments(int count) {
        Reply accepted = Reply.fixture("send-bill-sync-accepted.xml");
        List<UUID> documents = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            dian.reply("SendBillSync", new Reply(accepted.status(), accepted.body(), Duration.ofMillis(700), false));
            UUID id = fixtures.invoice();
            fixtures.pendingJob(id);
            documents.add(id);
        }
        return documents;
    }

    /** Polls until the condition holds, for at most 10 s. */
    static void await(BooleanSupplier condition) {
        long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        while (!condition.getAsBoolean()) {
            assertThat(System.nanoTime()).as("condition still false after 10 s").isLessThan(deadline);
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }
    }

    private static JobEntity job(UUID id) {
        return QuarkusTransaction.requiringNew().call(() -> JobEntity.findById(id));
    }

    static DocumentEntity document(UUID id) {
        return QuarkusTransaction.requiringNew().call(() -> DocumentEntity.findById(id));
    }
}
