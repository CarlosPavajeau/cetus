package com.cantte.cetus.worker.ops;

import static org.assertj.core.api.Assertions.assertThat;

import com.cantte.cetus.jobs.JobTypes;
import com.cantte.cetus.persistence.entity.DocumentEntity;
import com.cantte.cetus.persistence.entity.JobEntity;
import com.cantte.cetus.persistence.entity.NumberingRangeEntity;
import com.cantte.cetus.persistence.entity.NumberingRangeEntity.VerificationStatus;
import com.cantte.cetus.worker.notifications.Dates;
import com.cantte.cetus.worker.support.FakeDianResource;
import com.cantte.cetus.worker.support.WorkerFixtures;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The daily recheck against seeded data; other tests share the database, so it looks only at its own ranges. */
@QuarkusTest
@QuarkusTestResource(FakeDianResource.class)
class RangeResyncTest {

    @Inject
    RangeResync resync;

    @Inject
    WorkerFixtures fixtures;

    @Inject
    EntityManager em;

    private final LocalDate today = LocalDate.now(Dates.BOGOTA);

    @Test
    void anAnsweredLiveInvoiceRangeIsAskedAgainKeepingItsStatus() {
        UUID rangeId = liveRange("VERIFIED");
        OffsetDateTime before = load(rangeId).verificationRequestedAt;

        assertThat(resync.run(today)).contains(rangeId);

        NumberingRangeEntity range = load(rangeId);
        assertThat(range.verificationStatus).isEqualTo(VerificationStatus.VERIFIED);
        assertThat(range.verificationRequestedAt).isAfter(before);
        assertThat(jobs(rangeId)).isEqualTo(1);
    }

    @Test
    void aRangeAskedTodayIsNotAskedAgainByASecondRun() {
        UUID rangeId = liveRange("VERIFIED");

        assertThat(resync.run(today)).contains(rangeId);
        assertThat(resync.run(today)).doesNotContain(rangeId);
        assertThat(jobs(rangeId)).isEqualTo(1);
    }

    @Test
    void aRangeStillWaitingOrNeverAskedIsLeftAlone() {
        UUID pending = liveRange("PENDING");
        UUID neverAsked = liveRange(null);

        assertThat(resync.run(today)).doesNotContain(pending, neverAsked);
        assertThat(jobs(pending)).isZero();
        assertThat(jobs(neverAsked)).isZero();
    }

    @Test
    void aTestIssuersRangeIsNotAsked() {
        UUID rangeId = liveRange("VERIFIED");
        sql(
                "UPDATE billing.issuers SET environment = 'TEST' WHERE id = "
                        + "(SELECT issuer_id FROM billing.numbering_ranges WHERE id = ?1)",
                rangeId);

        assertThat(resync.run(today)).doesNotContain(rangeId);
    }

    /** The seeded invoice range of a fresh issuer, made LIVE with the given verification status. */
    private UUID liveRange(String status) {
        UUID documentId = fixtures.invoice();
        DocumentEntity document = QuarkusTransaction.requiringNew().call(() -> DocumentEntity.findById(documentId));
        sql("UPDATE billing.issuers SET environment = 'LIVE' WHERE id = ?1", document.issuerId);
        sql(
                "UPDATE billing.numbering_ranges SET verification_status = CAST(?2 AS text), "
                        + "verification_requested_at = now() - interval '1 day' WHERE id = ?1",
                document.numberingRangeId,
                status);
        return document.numberingRangeId;
    }

    private static NumberingRangeEntity load(UUID rangeId) {
        return QuarkusTransaction.requiringNew().call(() -> NumberingRangeEntity.findById(rangeId));
    }

    private static long jobs(UUID rangeId) {
        return QuarkusTransaction.requiringNew()
                .call(() ->
                        JobEntity.count("jobType = ?1 and referenceId = ?2", JobTypes.VERIFY_NUMBERING_RANGE, rangeId));
    }

    private void sql(String sql, Object... parameters) {
        QuarkusTransaction.requiringNew().run(() -> {
            var query = em.createNativeQuery(sql);
            for (int i = 0; i < parameters.length; i++) {
                query.setParameter(i + 1, parameters[i]);
            }
            query.executeUpdate();
        });
    }
}
