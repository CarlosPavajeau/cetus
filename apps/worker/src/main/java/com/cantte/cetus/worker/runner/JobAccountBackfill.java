package com.cantte.cetus.worker.runner;

import com.cantte.cetus.jobs.JobTypes;
import io.quarkus.scheduler.Scheduled;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import org.jboss.logging.Logger;

/**
 * Gives an account to the waiting jobs of the types shared among accounts that have none. A worker from before jobs
 * had accounts keeps enqueuing them without one until it is replaced, after the API has already migrated (V65
 * backfills only what existed then, and the API deploys first); unset, they would run outside their account's limit
 * (JobClaimer), retries included.
 *
 * <p>Scheduled, not run at startup: the API owns the migrations, so on a fresh database the worker can start before
 * the jobs table exists, and a failure here must never stop the worker. Repeating also covers the old worker still
 * running while the new one starts. With nothing to fill, each run is two index probes.
 */
@ApplicationScoped
public class JobAccountBackfill {

    private static final Logger LOG = Logger.getLogger(JobAccountBackfill.class);

    @Inject
    EntityManager em;

    @Scheduled(every = "5m", delayed = "1m", concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    void run() {
        int filled = backfill();
        if (filled > 0) {
            LOG.infof("Gave an account to %d waiting jobs enqueued without one", filled);
        }
    }

    /** @return the jobs that got an account */
    @Transactional
    public int backfill() {
        int documents = em.createNativeQuery("""
                        UPDATE billing.jobs j SET account_id = d.account_id
                        FROM billing.documents d
                        WHERE j.job_type = :type AND j.account_id IS NULL AND j.status IN ('PENDING', 'RUNNING')
                          AND d.id = j.reference_id
                        """)
                .setParameter("type", JobTypes.PROCESS_BATCH_DOCUMENT)
                .executeUpdate();
        int webhooks = em.createNativeQuery("""
                        UPDATE billing.jobs j SET account_id = e.account_id
                        FROM billing.webhook_deliveries w JOIN billing.webhook_endpoints e ON e.id = w.endpoint_id
                        WHERE j.job_type = :type AND j.account_id IS NULL AND j.status IN ('PENDING', 'RUNNING')
                          AND w.id = j.reference_id
                        """)
                .setParameter("type", JobTypes.DELIVER_WEBHOOK)
                .executeUpdate();
        return documents + webhooks;
    }
}
