package com.cantte.cetus.worker.handlers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cantte.cetus.aws.SecretCipher;
import com.cantte.cetus.domain.Ids;
import com.cantte.cetus.jobs.JobTypes;
import com.cantte.cetus.notifications.NotificationKind;
import com.cantte.cetus.persistence.entity.DocumentEntity;
import com.cantte.cetus.persistence.entity.JobEntity;
import com.cantte.cetus.persistence.entity.NotificationEntity;
import com.cantte.cetus.persistence.entity.NumberingRangeEntity;
import com.cantte.cetus.persistence.entity.NumberingRangeEntity.VerificationStatus;
import com.cantte.cetus.worker.runner.GiveUp;
import com.cantte.cetus.worker.support.FakeDian;
import com.cantte.cetus.worker.support.FakeDian.Reply;
import com.cantte.cetus.worker.support.FakeDianResource;
import com.cantte.cetus.worker.support.WorkerFixtures;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** GetNumberingRange against the range seeded by WorkerFixtures (the habilitación range SETP). */
@QuarkusTest
@QuarkusTestResource(FakeDianResource.class)
class VerifyNumberingRangeHandlerTest {

    private static final String OPERATION = "GetNumberingRange";

    @Inject
    VerifyNumberingRangeHandler handler;

    @Inject
    FakeDian dian;

    @Inject
    WorkerFixtures fixtures;

    @Inject
    SecretCipher cipher;

    @BeforeEach
    void reset() {
        dian.reset();
    }

    @Test
    void aRangeEqualToTheDiansIsVerified() {
        UUID rangeId = range(r -> {});
        dian.reply(OPERATION, Reply.fixture("get-numbering-range.xml"));

        handler.handle(job(rangeId));

        NumberingRangeEntity range = load(rangeId);
        assertThat(range.verificationStatus).isEqualTo(VerificationStatus.VERIFIED);
        assertThat(range.verificationError).isNull();
        assertThat(range.verifiedAt).isNotNull();
        String request = dian.calls().getFirst().body();
        assertThat(request)
                .contains("<wcf:accountCode>900123456</wcf:accountCode>")
                .contains("<wcf:accountCodeT>900123456</wcf:accountCodeT>")
                .contains("<wcf:softwareCode>");
    }

    @Test
    void aWrongTechnicalKeyIsAMismatchThatDoesNotRevealTheKeys() {
        UUID rangeId = range(r -> r.technicalKeySealed = cipher.sealText("0000000000000000000000000000000000000000"));
        dian.reply(OPERATION, Reply.fixture("get-numbering-range.xml"));

        handler.handle(job(rangeId));

        NumberingRangeEntity range = load(rangeId);
        assertThat(range.verificationStatus).isEqualTo(VerificationStatus.MISMATCH);
        assertThat(range.verificationError)
                .contains("clave técnica")
                .doesNotContain("fc8eac")
                .doesNotContain("00000000");
    }

    @Test
    void aRangeWithoutTechnicalKeyTakesTheDians() {
        UUID registered = range(r -> {});
        UUID rangeId = range(r -> r.technicalKeySealed = null);
        dian.reply(OPERATION, Reply.fixture("get-numbering-range.xml"));

        handler.handle(job(rangeId));

        NumberingRangeEntity range = load(rangeId);
        assertThat(range.verificationStatus).isEqualTo(VerificationStatus.VERIFIED);
        assertThat(cipher.openText(range.technicalKeySealed))
                .isEqualTo(cipher.openText(load(registered).technicalKeySealed));
    }

    @Test
    void aRangeWithoutTechnicalKeyTheDianDoesNotHaveKeepsItEmpty() {
        UUID rangeId = range(r -> {
            r.technicalKeySealed = null;
            r.prefix = "FE";
        });
        dian.reply(OPERATION, Reply.fixture("get-numbering-range.xml"));

        handler.handle(job(rangeId));

        NumberingRangeEntity range = load(rangeId);
        assertThat(range.verificationStatus).isEqualTo(VerificationStatus.MISMATCH);
        assertThat(range.technicalKeySealed).isNull();
    }

    @Test
    void differentNumbersAndAnUnknownPrefixAreMismatches() {
        UUID numbers = range(r -> r.rangeTo = 990000100);
        UUID prefix = range(r -> r.prefix = "FE");
        dian.reply(OPERATION, Reply.fixture("get-numbering-range.xml"), Reply.fixture("get-numbering-range.xml"));

        handler.handle(job(numbers));
        handler.handle(job(prefix));

        assertThat(load(numbers).verificationError).isEqualTo("hasta: Cetus 990000100, DIAN 995000000");
        assertThat(load(prefix).verificationStatus).isEqualTo(VerificationStatus.MISMATCH);
        assertThat(load(prefix).verificationError).contains("prefijo FE").contains("SETP (resolución 18760000001)");
    }

    @Test
    void aClientFaultGivesUpAndLeavesTheRangeInError() {
        UUID rangeId = range(r -> {});
        dian.reply(OPERATION, Reply.fault("fault-client.xml"));
        JobEntity job = job(rangeId);

        assertThatThrownBy(() -> handler.handle(job)).isInstanceOf(GiveUp.class);
        handler.onDead(job, "La DIAN rechazó la consulta");

        assertThat(load(rangeId).verificationStatus).isEqualTo(VerificationStatus.ERROR);
    }

    @Test
    void anAnswerToARequestReplacedSinceIsNotRecorded() {
        UUID rangeId = range(r -> {});
        dian.reply(OPERATION, Reply.fixture("get-numbering-range.xml"));
        OffsetDateTime newer = OffsetDateTime.now().plusSeconds(1);
        // The console asks again while the first run waits for the DIAN.
        dian.onCall(
                OPERATION,
                () -> QuarkusTransaction.requiringNew()
                        .run(() -> NumberingRangeEntity.update(
                                "verificationRequestedAt = ?1 where id = ?2", newer, rangeId)));

        handler.handle(job(rangeId));

        NumberingRangeEntity range = load(rangeId);
        assertThat(range.verificationStatus).isEqualTo(VerificationStatus.PENDING);
        assertThat(range.verifiedAt).isNull();
    }

    @Test
    void aDeadJobLeavesARequestWithANewerJobWaiting() {
        UUID rangeId = range(r -> {});
        JobEntity dead = job(rangeId);
        fixtures.pendingJob(JobTypes.VERIFY_NUMBERING_RANGE, rangeId);

        handler.onDead(dead, "La DIAN no respondió");

        assertThat(load(rangeId).verificationStatus).isEqualTo(VerificationStatus.PENDING);
    }

    @Test
    void aDeadJobAnswersTheRequestWhenOnlyAnOlderJobRemains() {
        UUID rangeId = range(r -> {});
        // Still running for an earlier request: whatever it learns is discarded.
        fixtures.pendingJob(JobTypes.VERIFY_NUMBERING_RANGE, rangeId);
        JobEntity dead = job(rangeId);
        dead.createdAt = OffsetDateTime.now().plusSeconds(1);

        handler.onDead(dead, "La DIAN no respondió");

        assertThat(load(rangeId).verificationStatus).isEqualTo(VerificationStatus.ERROR);
    }

    @Test
    void anOlderJobStillAnswersTheRequestAfterANewerOneDied() {
        UUID rangeId = range(r -> {});
        dian.reply(OPERATION, Reply.fixture("get-numbering-range.xml"));
        JobEntity newer = job(rangeId);
        newer.createdAt = OffsetDateTime.now().plusSeconds(1);
        // While this job waits for the DIAN, a job queued after it dies and leaves the range in ERROR.
        dian.onCall(OPERATION, () -> handler.onDead(newer, "La DIAN no respondió"));

        handler.handle(job(rangeId));

        NumberingRangeEntity range = load(rangeId);
        assertThat(range.verificationStatus).isEqualTo(VerificationStatus.VERIFIED);
        assertThat(range.verificationError).isNull();
    }

    @Test
    void anErrorKeepsWhenTheRangeWasLastVerified() {
        // At the database's precision, so the stored value is exactly this one.
        OffsetDateTime verified = OffsetDateTime.now().minusDays(3).truncatedTo(ChronoUnit.MICROS);
        UUID rangeId = range(r -> r.verifiedAt = verified);
        dian.reply(OPERATION, Reply.fault("fault-client.xml"));
        JobEntity job = job(rangeId);

        assertThatThrownBy(() -> handler.handle(job)).isInstanceOf(GiveUp.class);
        handler.onDead(job, "La DIAN rechazó la consulta");

        NumberingRangeEntity range = load(rangeId);
        assertThat(range.verificationStatus).isEqualTo(VerificationStatus.ERROR);
        assertThat(range.verifiedAt).isAtSameInstantAs(verified);
    }

    @Test
    void aDailyRecheckThatFindsAChangeAtTheDianNotifiesTheFiscalContactOncePerChange() {
        UUID rangeId = range(r -> {
            r.verificationStatus = VerificationStatus.VERIFIED;
            r.verifiedAt = OffsetDateTime.now().minusDays(1);
            r.rangeTo = 990000100;
        });
        dian.reply(
                OPERATION,
                Reply.fixture("get-numbering-range.xml"),
                Reply.fixture("get-numbering-range.xml"),
                Reply.fixture("get-numbering-range.xml"));

        handler.handle(job(rangeId));
        handler.handle(job(rangeId));

        NumberingRangeEntity range = load(rangeId);
        assertThat(range.verificationStatus).isEqualTo(VerificationStatus.MISMATCH);
        assertThat(range.verificationError).isEqualTo("hasta: Cetus 990000100, DIAN 995000000");
        assertThat(notices(rangeId)).singleElement().satisfies(notice -> {
            assertThat(notice.kind).isEqualTo(NotificationKind.RANGE_MISMATCH.name());
            assertThat(notice.data)
                    .containsEntry("prefix", "SETP")
                    .containsEntry("differences", "hasta: Cetus 990000100, DIAN 995000000")
                    .containsKey("issuerId");
        });

        // The next day's recheck finds another difference: another change.
        QuarkusTransaction.requiringNew()
                .run(() -> NumberingRangeEntity.update(
                        "rangeTo = 990000200, verificationRequestedAt = ?1 where id = ?2",
                        OffsetDateTime.now().plusSeconds(1),
                        rangeId));
        handler.handle(job(rangeId));
        assertThat(notices(rangeId)).hasSize(2);
    }

    @Test
    void aFirstVerificationThatDiffersIsShownInTheConsoleWithoutAnEmail() {
        UUID rangeId = range(r -> r.rangeTo = 990000100);
        dian.reply(OPERATION, Reply.fixture("get-numbering-range.xml"));

        handler.handle(job(rangeId));

        assertThat(load(rangeId).verificationStatus).isEqualTo(VerificationStatus.MISMATCH);
        assertThat(notices(rangeId)).isEmpty();
    }

    @Test
    void aFirstAnswerAfterAnErrorThatDiffersSendsNoEmail() {
        // The first job died without an answer; the daily recheck brings the first one.
        UUID rangeId = range(r -> {
            r.verificationStatus = VerificationStatus.ERROR;
            r.rangeTo = 990000100;
        });
        dian.reply(OPERATION, Reply.fixture("get-numbering-range.xml"));

        handler.handle(job(rangeId));

        assertThat(load(rangeId).verificationStatus).isEqualTo(VerificationStatus.MISMATCH);
        assertThat(notices(rangeId)).isEmpty();
    }

    @Test
    void aSlowerRunDoesNotReplaceTheAnswerAlreadyGivenToTheSameRequest() {
        UUID rangeId = range(r -> {});
        dian.reply(OPERATION, Reply.fixture("get-numbering-range.xml"));
        // While this run waits for the DIAN, another run of the same request answers it with a difference.
        dian.onCall(
                OPERATION,
                () -> QuarkusTransaction.requiringNew()
                        .run(() -> NumberingRangeEntity.update(
                                "verificationStatus = ?1, verificationError = ?2, verifiedAt = ?3 where id = ?4",
                                VerificationStatus.MISMATCH,
                                "hasta: Cetus 1, DIAN 2",
                                OffsetDateTime.now().plusSeconds(1),
                                rangeId)));

        handler.handle(job(rangeId));

        NumberingRangeEntity range = load(rangeId);
        assertThat(range.verificationStatus).isEqualTo(VerificationStatus.MISMATCH);
        assertThat(range.verificationError).isEqualTo("hasta: Cetus 1, DIAN 2");
    }

    @Test
    void aDailyRecheckOfAVerifiedRangeTheDianDoesNotAnswerKeepsItVerified() {
        OffsetDateTime verified = OffsetDateTime.now().minusDays(1).truncatedTo(ChronoUnit.MICROS);
        UUID rangeId = range(r -> {
            r.verificationStatus = VerificationStatus.VERIFIED;
            r.verifiedAt = verified;
        });
        dian.reply(OPERATION, Reply.fault("fault-client.xml"));
        JobEntity job = job(rangeId);

        assertThatThrownBy(() -> handler.handle(job)).isInstanceOf(GiveUp.class);
        handler.onDead(job, "La DIAN rechazó la consulta");

        NumberingRangeEntity range = load(rangeId);
        assertThat(range.verificationStatus).isEqualTo(VerificationStatus.VERIFIED);
        assertThat(range.verifiedAt).isAtSameInstantAs(verified);
    }

    @Test
    void aDailyRecheckThatStillMatchesMovesTheVerificationDate() {
        OffsetDateTime verified = OffsetDateTime.now().minusDays(1);
        UUID rangeId = range(r -> {
            r.verificationStatus = VerificationStatus.VERIFIED;
            r.verifiedAt = verified;
        });
        dian.reply(OPERATION, Reply.fixture("get-numbering-range.xml"));

        handler.handle(job(rangeId));

        NumberingRangeEntity range = load(rangeId);
        assertThat(range.verificationStatus).isEqualTo(VerificationStatus.VERIFIED);
        assertThat(range.verifiedAt).isAfter(verified);
        assertThat(notices(rangeId)).isEmpty();
    }

    private static List<NotificationEntity> notices(UUID rangeId) {
        return QuarkusTransaction.requiringNew()
                .call(() -> NotificationEntity.list("dedupKey like ?1", "range_mismatch:" + rangeId + ":%"));
    }

    /** A copy of the seeded invoice range, changed by {@code change}, so tests do not share a range. */
    private UUID range(Consumer<NumberingRangeEntity> change) {
        UUID invoiceId = fixtures.invoice();
        return QuarkusTransaction.requiringNew().call(() -> {
            DocumentEntity invoice = DocumentEntity.findById(invoiceId);
            NumberingRangeEntity seeded = NumberingRangeEntity.findById(invoice.numberingRangeId);
            seeded.status = "EXHAUSTED";
            NumberingRangeEntity range = new NumberingRangeEntity();
            range.id = Ids.newId();
            range.issuerId = seeded.issuerId;
            range.documentType = seeded.documentType;
            range.resolutionNumber = seeded.resolutionNumber;
            range.resolutionDate = seeded.resolutionDate;
            range.prefix = seeded.prefix;
            range.rangeFrom = seeded.rangeFrom;
            range.rangeTo = seeded.rangeTo;
            range.nextNumber = seeded.rangeFrom;
            range.validFrom = seeded.validFrom;
            range.validTo = seeded.validTo;
            range.technicalKeySealed = seeded.technicalKeySealed;
            range.verificationStatus = VerificationStatus.PENDING;
            range.verificationRequestedAt = OffsetDateTime.now();
            change.accept(range);
            range.persist();
            return range.id;
        });
    }

    private static JobEntity job(UUID rangeId) {
        JobEntity job = new JobEntity();
        job.id = Ids.newId();
        job.jobType = JobTypes.VERIFY_NUMBERING_RANGE;
        job.referenceId = rangeId;
        job.attempts = 1;
        job.runAt = OffsetDateTime.now();
        job.createdAt = OffsetDateTime.now().minusMinutes(1);
        return job;
    }

    private static NumberingRangeEntity load(UUID rangeId) {
        return QuarkusTransaction.requiringNew().call(() -> NumberingRangeEntity.findById(rangeId));
    }
}
