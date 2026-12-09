package com.cantte.cetus.worker.ops;

import com.cantte.cetus.jobs.JobQueue;
import com.cantte.cetus.jobs.JobTypes;
import com.cantte.cetus.persistence.entity.NumberingRangeEntity;
import com.cantte.cetus.worker.notifications.Dates;
import io.quarkus.scheduler.Scheduled;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.jboss.logging.Logger;

/**
 * Once a day, asks the DIAN again about every production invoice range in force that it already answered, so a
 * resolution changed or annulled there shows in the console and reaches the FISCAL contact
 * (VerifyNumberingRangeHandler). The range keeps its status while it waits; a range still waiting, or never asked,
 * is left alone, and so is one already asked today. Safe on many replicas: a run holds a Postgres advisory lock, a
 * replica that does not get it skips the run, and one that runs after it finds every range asked today.
 */
@ApplicationScoped
public class RangeResync {

    private static final Logger LOG = Logger.getLogger(RangeResync.class);
    /** Advisory lock id shared by every replica ("cetusrng" in ASCII). */
    private static final long LOCK_ID = 0x6365747573_726e67L;

    @Inject
    EntityManager em;

    @Inject
    JobQueue jobs;

    @Scheduled(
            cron = "${cetus.range-sync.cron}",
            timeZone = "America/Bogota",
            concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    void daily() {
        run(LocalDate.now(Dates.BOGOTA));
    }

    /** @return the ranges asked again */
    @Transactional
    @SuppressWarnings("unchecked")
    public List<UUID> run(LocalDate today) {
        if (!Boolean.TRUE.equals(em.createNativeQuery("SELECT pg_try_advisory_xact_lock(:id)")
                .setParameter("id", LOCK_ID)
                .getSingleResult())) {
            return List.of();
        }
        List<UUID> ranges = em.createNativeQuery("""
                        UPDATE billing.numbering_ranges r SET verification_requested_at = now()
                        FROM billing.issuers i
                        WHERE i.id = r.issuer_id AND i.environment = 'LIVE' AND r.document_type = 'INVOICE'
                          AND r.verification_status IN ('VERIFIED', 'MISMATCH', 'ERROR')
                          AND (r.verification_requested_at IS NULL OR r.verification_requested_at < :since) AND %s
                        RETURNING r.id
                        """.formatted(NumberingRangeEntity.sqlUsable("r", ":today")))
                .setParameter("today", today)
                .setParameter("since", today.atStartOfDay(Dates.BOGOTA).toOffsetDateTime())
                .getResultList();
        ranges.forEach(range -> jobs.enqueue(JobTypes.VERIFY_NUMBERING_RANGE, range));
        if (!ranges.isEmpty()) {
            LOG.infof("Range resync: asking the DIAN again about %d ranges", ranges.size());
        }
        return ranges;
    }
}
