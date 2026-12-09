package com.cantte.cetus.worker.handlers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cantte.cetus.domain.Ids;
import com.cantte.cetus.jobs.JobTypes;
import com.cantte.cetus.persistence.entity.DianRangeLookupEntity;
import com.cantte.cetus.persistence.entity.DianRangeLookupEntity.LookupStatus;
import com.cantte.cetus.persistence.entity.DocumentEntity;
import com.cantte.cetus.persistence.entity.JobEntity;
import com.cantte.cetus.worker.runner.GiveUp;
import com.cantte.cetus.worker.support.FakeDian;
import com.cantte.cetus.worker.support.FakeDian.Reply;
import com.cantte.cetus.worker.support.FakeDianResource;
import com.cantte.cetus.worker.support.WorkerFixtures;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** GetNumberingRange for the issuer seeded by WorkerFixtures, whose software the fake DIAN answers. */
@QuarkusTest
@QuarkusTestResource(FakeDianResource.class)
class LookupDianRangesHandlerTest {

    private static final String OPERATION = "GetNumberingRange";

    @Inject
    LookupDianRangesHandler handler;

    @Inject
    FakeDian dian;

    @Inject
    WorkerFixtures fixtures;

    @Inject
    EntityManager em;

    @BeforeEach
    void reset() {
        dian.reset();
    }

    @Test
    void theDiansRangesAreKeptWithoutTheirTechnicalKeys() {
        UUID issuerId = requested();
        dian.reply(OPERATION, Reply.fixture("get-numbering-range.xml"));

        handler.handle(job(issuerId));

        DianRangeLookupEntity lookup = load(issuerId);
        assertThat(lookup.status).isEqualTo(LookupStatus.ANSWERED);
        assertThat(lookup.answeredAt).isNotNull();
        assertThat(lookup.error).isNull();
        assertThat(lookup.ranges)
                .containsExactly(new DianRangeLookupEntity.Range(
                        "18760000001",
                        LocalDate.of(2019, 1, 19),
                        "SETP",
                        990000000L,
                        995000000L,
                        LocalDate.of(2019, 1, 19),
                        LocalDate.of(2030, 1, 19)));
        String stored = QuarkusTransaction.requiringNew().call(() -> (String)
                em.createNativeQuery("SELECT ranges::text FROM billing.dian_range_lookups WHERE issuer_id = ?1")
                        .setParameter(1, issuerId)
                        .getSingleResult());
        assertThat(stored).doesNotContain("fc8eac").doesNotContainIgnoringCase("technicalKey");
    }

    @Test
    void anAnswerToARequestReplacedSinceIsNotRecorded() {
        UUID issuerId = requested();
        dian.reply(OPERATION, Reply.fixture("get-numbering-range.xml"));
        OffsetDateTime newer = OffsetDateTime.now().plusSeconds(1);
        // The console asks again while the first run waits for the DIAN.
        dian.onCall(
                OPERATION,
                () -> QuarkusTransaction.requiringNew()
                        .run(() ->
                                DianRangeLookupEntity.update("requestedAt = ?1 where issuerId = ?2", newer, issuerId)));

        handler.handle(job(issuerId));

        DianRangeLookupEntity lookup = load(issuerId);
        assertThat(lookup.status).isEqualTo(LookupStatus.PENDING);
        assertThat(lookup.ranges).isEmpty();
    }

    @Test
    void aClientFaultGivesUpAndLeavesTheLookupInError() {
        UUID issuerId = requested();
        dian.reply(OPERATION, Reply.fault("fault-client.xml"));
        JobEntity job = job(issuerId);

        assertThatThrownBy(() -> handler.handle(job)).isInstanceOf(GiveUp.class);
        handler.onDead(job, "La DIAN rechazó la consulta");

        DianRangeLookupEntity lookup = load(issuerId);
        assertThat(lookup.status).isEqualTo(LookupStatus.ERROR);
        assertThat(lookup.error).contains("La DIAN rechazó la consulta");
    }

    @Test
    void aDeadJobLeavesARequestWithANewerJobWaiting() {
        UUID issuerId = requested();
        JobEntity dead = job(issuerId);
        fixtures.pendingJob(JobTypes.LOOKUP_DIAN_RANGES, issuerId);

        handler.onDead(dead, "La DIAN no respondió");

        assertThat(load(issuerId).status).isEqualTo(LookupStatus.PENDING);
    }

    /** The seeded issuer of a fresh invoice, with a lookup waiting for the DIAN. */
    private UUID requested() {
        UUID invoiceId = fixtures.invoice();
        return QuarkusTransaction.requiringNew().call(() -> {
            DocumentEntity invoice = DocumentEntity.findById(invoiceId);
            DianRangeLookupEntity lookup = new DianRangeLookupEntity();
            lookup.issuerId = invoice.issuerId;
            lookup.status = LookupStatus.PENDING;
            // At the database's precision, so the job reads back exactly this request.
            lookup.requestedAt = OffsetDateTime.now().truncatedTo(ChronoUnit.MICROS);
            lookup.ranges = List.of();
            lookup.persist();
            return invoice.issuerId;
        });
    }

    private static JobEntity job(UUID issuerId) {
        JobEntity job = new JobEntity();
        job.id = Ids.newId();
        job.jobType = JobTypes.LOOKUP_DIAN_RANGES;
        job.referenceId = issuerId;
        job.attempts = 1;
        job.runAt = OffsetDateTime.now();
        job.createdAt = OffsetDateTime.now().minusMinutes(1);
        return job;
    }

    private static DianRangeLookupEntity load(UUID issuerId) {
        return QuarkusTransaction.requiringNew().call(() -> DianRangeLookupEntity.findByIssuer(issuerId));
    }
}
