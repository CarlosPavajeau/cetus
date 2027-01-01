package com.cantte.cetus.worker.runner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.cantte.cetus.domain.Ids;
import com.cantte.cetus.jobs.JobQueue;
import com.cantte.cetus.persistence.entity.JobEntity;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/** When an enqueued job is due. The claim compares it with the database's clock, whatever the application's says. */
@QuarkusTest
class JobQueueTest {

    @Inject
    JobQueue queue;

    @Test
    void aJobWithoutDelayIsDueByTheDatabaseClockOnceCommitted() {
        List<UUID> jobs = QuarkusTransaction.requiringNew()
                .call(() -> IntStream.range(0, 20)
                        .mapToObj(i -> queue.enqueue("TEST_QUEUE", Ids.newId()))
                        .toList());

        QuarkusTransaction.requiringNew().run(() -> {
            // created_at is the database's time when the transaction began, and now() when this one did.
            assertThat(JobEntity.getEntityManager()
                            .createNativeQuery(
                                    "SELECT count(*) FROM billing.jobs WHERE id IN (:ids) AND run_at BETWEEN created_at AND now()",
                                    Long.class)
                            .setParameter("ids", jobs)
                            .getSingleResult())
                    .isEqualTo(20L);
            // Claimed by run_at: those of one transaction keep the order they were enqueued in.
            assertThat(JobEntity.getEntityManager()
                            .createNativeQuery(
                                    "SELECT id FROM billing.jobs WHERE id IN (:ids) ORDER BY run_at, id", UUID.class)
                            .setParameter("ids", jobs)
                            .getResultList())
                    .isEqualTo(jobs);
        });
    }

    @Test
    void aDelayedJobWaitsItsDelay() {
        UUID job = QuarkusTransaction.requiringNew()
                .call(() -> queue.enqueue("TEST_QUEUE", Ids.newId(), Duration.ofMinutes(10)));

        BigDecimal seconds = (BigDecimal) QuarkusTransaction.requiringNew()
                .call(() -> JobEntity.getEntityManager()
                        .createNativeQuery(
                                "SELECT extract(epoch FROM run_at - created_at) FROM billing.jobs WHERE id = :id")
                        .setParameter("id", job)
                        .getSingleResult());
        assertThat(seconds).isCloseTo(BigDecimal.valueOf(600), within(BigDecimal.valueOf(30)));
    }

    @Test
    void savingAJobAgainKeepsWhenItIsDue() {
        UUID job = QuarkusTransaction.requiringNew().call(() -> queue.enqueue("TEST_QUEUE", Ids.newId()));
        OffsetDateTime due = runAt(job);

        QuarkusTransaction.requiringNew().run(() -> JobEntity.<JobEntity>findById(job).lastError = "x");

        assertThat(runAt(job)).isEqualTo(due);
    }

    private static OffsetDateTime runAt(UUID job) {
        return QuarkusTransaction.requiringNew().call(() -> JobEntity.<JobEntity>findById(job).runAt);
    }
}
