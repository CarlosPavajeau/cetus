package com.cantte.cetus.worker.runner;

import static org.assertj.core.api.Assertions.assertThat;

import com.cantte.cetus.domain.Ids;
import com.cantte.cetus.jobs.JobClaimer;
import com.cantte.cetus.persistence.entity.JobEntity;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

@QuarkusTest
class JobClaimerTest {

    @Inject
    JobClaimer claimer;

    @Test
    void claimsUpToEachTypesLimitAndTheTotal() {
        // Types of their own, so jobs other tests left behind are not claimed here.
        String a = "TEST_A_" + Ids.newId();
        String b = "TEST_B_" + Ids.newId();
        String ignored = "TEST_C_" + Ids.newId();
        for (int i = 0; i < 5; i++) {
            pending(a, 60 - i);
            pending(b, 30 - i);
            pending(ignored, 90 - i);
        }

        List<JobEntity> claimed =
                claimer.claim("worker-test", Map.of(a, 2, b, 5, "UNUSED", 0), 4, Duration.ofMinutes(5));

        assertThat(claimed).extracting(job -> job.jobType).containsExactlyInAnyOrder(a, a, b, b);
        assertThat(claimed).allMatch(job -> "RUNNING".equals(job.status) && "worker-test".equals(job.lockedBy));
        assertThat(claimer.claim("worker-test", Map.of(a, 5), 10, Duration.ofMinutes(5)))
                .hasSize(3);
        assertThat(claimer.claim("worker-test", Map.of(), 10, Duration.ofMinutes(5)))
                .isEmpty();
    }

    @Test
    void aRunWhoseLeaseExpiredCannotWriteOverTheNextClaim() {
        String type = "TEST_D_" + Ids.newId();
        pending(type, 1);
        JobEntity first =
                claimer.claim("worker-a", Map.of(type, 1), 1, Duration.ZERO).getFirst();
        JobEntity second = claimer.claim("worker-b", Map.of(type, 1), 1, Duration.ofMinutes(5))
                .getFirst();

        assertThat(second.id).isEqualTo(first.id);
        assertThat(second.claimId).isNotEqualTo(first.claimId);
        assertThat(claimer.done(first)).isFalse();
        assertThat(claimer.reschedule(first, Duration.ofMinutes(1))).isFalse();
        assertThat(claimer.extend(first, Duration.ofMinutes(5))).isFalse();
        assertThat(claimer.kill(first, "late")).isFalse();
        assertThat(stored(first.id).status).isEqualTo("RUNNING");

        assertThat(claimer.done(second)).isTrue();
        assertThat(claimer.fail(first, "late")).isEqualTo(JobClaimer.Failure.LOST);
        assertThat(stored(first.id).status).isEqualTo("DONE");
    }

    @Test
    void aFailureCountsTheAttemptsOfTheRow() {
        String type = "TEST_E_" + Ids.newId();
        pending(type, 1);
        JobEntity job = claimer.claim("worker-a", Map.of(type, 1), 1, Duration.ofMinutes(5))
                .getFirst();
        job.maxAttempts = 99;
        QuarkusTransaction.requiringNew().run(() -> JobEntity.update("maxAttempts = 1 where id = ?1", job.id));

        assertThat(claimer.fail(job, "boom")).isEqualTo(JobClaimer.Failure.DEAD);
        assertThat(stored(job.id).status).isEqualTo("DEAD");
    }

    @Test
    void tellsHowLongUntilTheNextJobOfTheTypesIsDue() {
        String type = "TEST_F_" + Ids.newId();
        String other = "TEST_G_" + Ids.newId();
        assertThat(claimer.untilNextDue(Set.of(type))).isEmpty();

        pending(type, -120);
        pending(type, -60);
        pending(other, -10);
        assertThat(claimer.untilNextDue(Set.of(type)))
                .hasValueSatisfying(due -> assertThat(due).isBetween(Duration.ofSeconds(50), Duration.ofSeconds(60)));

        pending(type, 1);
        assertThat(claimer.untilNextDue(Set.of(type)))
                .hasValueSatisfying(due -> assertThat(due).isNegative());

        // A running job is due again when its lease ends.
        claimer.claim("worker-test", Map.of(type, 1), 1, Duration.ofSeconds(30));
        assertThat(claimer.untilNextDue(Set.of(type)))
                .hasValueSatisfying(due -> assertThat(due).isBetween(Duration.ofSeconds(20), Duration.ofSeconds(30)));
    }

    @Test
    void anAccountWithOneJobGoesBeforeTheBacklogOfAnother() {
        String type = "TEST_H_" + Ids.newId();
        UUID busy = Ids.newId();
        UUID quiet = Ids.newId();
        for (int i = 0; i < 100; i++) {
            pending(type, busy, 600 - i);
        }
        UUID single = pending(type, quiet, 1);

        // Its job is the newest, and is still claimed in the first round.
        List<JobEntity> claimed =
                claimer.claim("worker-test", Map.of(type, 4), 4, Duration.ofMinutes(5), Map.of(type, 4));
        assertThat(claimed).extracting(job -> job.id).contains(single);
        assertThat(claimed).filteredOn(job -> busy.equals(job.accountId)).hasSize(3);
    }

    @Test
    void theNextFreeSlotGoesToTheAccountWithFewerJobsRunning() {
        String type = "TEST_O_" + Ids.newId();
        UUID busy = Ids.newId();
        UUID quiet = Ids.newId();
        for (int i = 0; i < 10; i++) {
            pending(type, busy, 600 - i);
        }
        UUID single = pending(type, quiet, 1);

        // The busy account takes the first slot on its own: its oldest job ties with the quiet one and is older.
        assertThat(claimer.claim("worker-test", Map.of(type, 1), 1, Duration.ofMinutes(5), Map.of(type, 4)))
                .extracting(job -> job.accountId)
                .containsExactly(busy);
        // With one of its jobs running, the quiet account's job is claimed next.
        assertThat(claimer.claim("worker-test", Map.of(type, 1), 1, Duration.ofMinutes(5), Map.of(type, 4)))
                .extracting(job -> job.id)
                .containsExactly(single);
    }

    @Test
    void anAccountAloneUsesEverySlotOfTheType() {
        String type = "TEST_I_" + Ids.newId();
        UUID account = Ids.newId();
        for (int i = 0; i < 10; i++) {
            pending(type, account, 60 - i);
        }

        assertThat(claimer.claim("worker-test", Map.of(type, 4), 4, Duration.ofMinutes(5), Map.of(type, 4)))
                .hasSize(4);
    }

    @Test
    void theAccountLimitCapsRunningJobsButNotJobsWithoutAnAccount() {
        String type = "TEST_J_" + Ids.newId();
        UUID account = Ids.newId();
        for (int i = 0; i < 5; i++) {
            pending(type, account, 60 - i);
            pending(type, null, 30 - i);
        }

        List<JobEntity> first =
                claimer.claim("worker-test", Map.of(type, 8), 8, Duration.ofMinutes(5), Map.of(type, 2));
        assertThat(first).filteredOn(job -> account.equals(job.accountId)).hasSize(2);
        assertThat(first).filteredOn(job -> job.accountId == null).hasSize(5);
        // Its two jobs still run: the account gets no more until one ends.
        assertThat(claimer.claim("worker-test", Map.of(type, 8), 8, Duration.ofMinutes(5), Map.of(type, 2)))
                .isEmpty();

        claimer.done(first.stream()
                .filter(job -> account.equals(job.accountId))
                .findFirst()
                .orElseThrow());
        assertThat(claimer.claim("worker-test", Map.of(type, 8), 8, Duration.ofMinutes(5), Map.of(type, 2)))
                .extracting(job -> job.accountId)
                .containsExactly(account);
    }

    @Test
    void aRunningJobWhoseLeaseExpiredNoLongerCountsAgainstItsAccount() {
        String type = "TEST_K_" + Ids.newId();
        UUID account = Ids.newId();
        pending(type, account, 60);
        pending(type, account, 30);
        JobEntity stalled = claimer.claim("worker-a", Map.of(type, 1), 1, Duration.ZERO, Map.of(type, 1))
                .getFirst();

        // The stalled job is due again and takes the account's only slot; the other one waits.
        assertThat(claimer.claim("worker-b", Map.of(type, 2), 2, Duration.ofMinutes(5), Map.of(type, 1)))
                .extracting(job -> job.id)
                .containsExactly(stalled.id);
    }

    @Test
    void theTotalKeepsTheFairOrderWithinAType() {
        String fair = "TEST_L_" + Ids.newId();
        String other = "TEST_M_" + Ids.newId();
        UUID busy = Ids.newId();
        UUID quiet = Ids.newId();
        pending(fair, busy, 600);
        pending(fair, busy, 500);
        pending(fair, busy, 400);
        claimer.claim("worker-test", Map.of(fair, 1), 1, Duration.ofMinutes(5), Map.of(fair, 4));
        UUID single = pending(fair, quiet, 1);
        UUID oldest = pending(other, null, 900);

        // Two free slots: the oldest job of the other type, then the quiet account's job, though the busy account's
        // waiting jobs are older.
        assertThat(claimer.claim("worker-test", Map.of(fair, 2, other, 2), 2, Duration.ofMinutes(5), Map.of(fair, 4)))
                .extracting(job -> job.id)
                .containsExactlyInAnyOrder(oldest, single);
    }

    @Test
    void anAccountOverALoweredLimitGetsNothingAndOthersStillDo() {
        String type = "TEST_P_" + Ids.newId();
        UUID over = Ids.newId();
        UUID other = Ids.newId();
        for (int i = 0; i < 5; i++) {
            pending(type, over, 600 - i);
        }
        assertThat(claimer.claim("worker-test", Map.of(type, 3), 3, Duration.ofMinutes(5), Map.of(type, 3)))
                .hasSize(3);
        UUID waiting = pending(type, other, 1);

        // The limit drops to 1 while the account runs 3.
        assertThat(claimer.claim("worker-test", Map.of(type, 4), 4, Duration.ofMinutes(5), Map.of(type, 1)))
                .extracting(job -> job.id)
                .containsExactly(waiting);
    }

    @Test
    void jobsOfATypeWithTheSameTimeKeepTheirFairOrderWhenTheTotalCuts() {
        String type = "TEST_Q_" + Ids.newId();
        UUID busy = Ids.newId();
        UUID quiet = Ids.newId();
        pending(type, busy, 600);
        claimer.claim("worker-test", Map.of(type, 1), 1, Duration.ofMinutes(5), Map.of(type, 4));
        OffsetDateTime same = OffsetDateTime.now().minusSeconds(30);
        for (int i = 0; i < 10; i++) {
            pending(type, busy, same);
        }
        UUID single = pending(type, quiet, same);

        // Both are due at the same instant: the quiet account's job goes first, as it would without the cut.
        assertThat(claimer.claim("worker-test", Map.of(type, 4), 1, Duration.ofMinutes(5), Map.of(type, 4)))
                .extracting(job -> job.id)
                .containsExactly(single);
    }

    @Test
    void aClaimWaitsForTheOneInFlightSoAnAccountNeverRunsPastItsLimit() throws Exception {
        String type = "TEST_R_" + Ids.newId();
        UUID account = Ids.newId();
        UUID first = pending(type, account, 60);
        UUID second = pending(type, account, 50);
        java.util.concurrent.CountDownLatch claimed = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);

        try (var executor = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            // A claim in flight: it took the type's claim lock and its two jobs, and has not committed yet.
            var inFlight =
                    executor.submit(() -> QuarkusTransaction.requiringNew().run(() -> {
                        JobEntity.getEntityManager()
                                .createNativeQuery("SELECT 1 FROM pg_advisory_xact_lock(hashtextextended(:key, 0))")
                                .setParameter("key", JobClaimer.claimLockKey(type))
                                .getSingleResult();
                        JobEntity.update(
                                "status = 'RUNNING', lockedUntil = ?1 where id in ?2",
                                OffsetDateTime.now().plusMinutes(5),
                                List.of(first, second));
                        claimed.countDown();
                        try {
                            release.await();
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        }
                    }));
            claimed.await();
            // Enqueued before the claim began, committed while it runs: due before the jobs it took.
            pending(type, account, 120);
            pending(type, account, 110);

            var next = executor.submit(
                    () -> claimer.claim("worker-b", Map.of(type, 4), 4, Duration.ofMinutes(5), Map.of(type, 2)));
            Thread.sleep(500);
            release.countDown();
            inFlight.get();

            assertThat(next.get()).isEmpty();
        }
    }

    @Test
    void concurrentClaimsNeverTakeTheSameJob() throws Exception {
        String type = "TEST_N_" + Ids.newId();
        List<UUID> accounts = List.of(Ids.newId(), Ids.newId(), Ids.newId());
        for (int i = 0; i < 60; i++) {
            pending(type, accounts.get(i % 3), 600 - i);
        }

        List<JobEntity> claimed = new java.util.concurrent.CopyOnWriteArrayList<>();
        try (var executor = java.util.concurrent.Executors.newFixedThreadPool(4)) {
            List<java.util.concurrent.Future<?>> runs = new java.util.ArrayList<>();
            for (int w = 0; w < 4; w++) {
                String worker = "worker-" + w;
                runs.add(executor.submit(() -> {
                    for (int round = 0; round < 200 && claimed.size() < 60; round++) {
                        List<JobEntity> jobs =
                                claimer.claim(worker, Map.of(type, 4), 4, Duration.ofMinutes(5), Map.of(type, 60));
                        claimed.addAll(jobs);
                        jobs.forEach(claimer::done);
                    }
                }));
            }
            for (var run : runs) {
                run.get();
            }
        }

        assertThat(claimed).extracting(job -> job.id).doesNotHaveDuplicates().hasSize(60);
        assertThat(QuarkusTransaction.requiringNew()
                        .call(() -> JobEntity.count("jobType = ?1 and status <> 'DONE'", type)))
                .isZero();
    }

    private static JobEntity stored(UUID id) {
        return QuarkusTransaction.requiringNew().call(() -> JobEntity.findById(id));
    }

    private static void pending(String type, int secondsAgo) {
        pending(type, null, secondsAgo);
    }

    private static UUID pending(String type, UUID accountId, int secondsAgo) {
        return pending(type, accountId, OffsetDateTime.now().minusSeconds(secondsAgo));
    }

    private static UUID pending(String type, UUID accountId, OffsetDateTime runAt) {
        return QuarkusTransaction.requiringNew().call(() -> {
            JobEntity job = new JobEntity();
            job.id = Ids.newId();
            job.jobType = type;
            job.accountId = accountId;
            job.runAt = runAt;
            job.updatedAt = OffsetDateTime.now();
            job.persist();
            return job.id;
        });
    }
}
