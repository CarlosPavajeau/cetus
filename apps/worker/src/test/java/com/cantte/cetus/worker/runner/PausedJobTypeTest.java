package com.cantte.cetus.worker.runner;

import static org.assertj.core.api.Assertions.assertThat;

import com.cantte.cetus.domain.Ids;
import com.cantte.cetus.jobs.JobTypes;
import com.cantte.cetus.persistence.entity.JobEntity;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import jakarta.inject.Inject;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** A type limit of 0 pauses the type, even one shared among accounts (cetus.jobs.account-limit). */
@QuarkusTest
@TestProfile(PausedJobTypeTest.Paused.class)
class PausedJobTypeTest {

    public static class Paused implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of("cetus.jobs.limit.DELIVER_WEBHOOK", "0", "cetus.jobs.account-limit.DELIVER_WEBHOOK", "2");
        }
    }

    @Inject
    JobRunner runner;

    @Test
    void theWorkerStartsAndLeavesThePausedTypesJobsWaiting() {
        UUID id = QuarkusTransaction.requiringNew().call(() -> {
            JobEntity job = new JobEntity();
            job.id = Ids.newId();
            job.jobType = JobTypes.DELIVER_WEBHOOK;
            job.referenceId = Ids.newId();
            job.accountId = Ids.newId();
            job.runAt = OffsetDateTime.now().minusMinutes(1);
            job.updatedAt = OffsetDateTime.now();
            job.persist();
            return job.id;
        });

        runner.wake();

        JobEntity stored = QuarkusTransaction.requiringNew().call(() -> JobEntity.findById(id));
        assertThat(stored.status).isEqualTo("PENDING");
        assertThat(stored.attempts).isZero();
    }
}
