package com.cantte.cetus.jobs;

import com.cantte.cetus.persistence.entity.JobEntity;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import jakarta.transaction.Transactional;
import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Claims ready jobs with FOR UPDATE SKIP LOCKED, so several workers never take the same job.
 * A RUNNING job whose lock expired (worker crashed) becomes claimable again. Locks taken on rows beyond
 * the total are released when the claim's transaction ends.
 *
 * <p>Every claim stamps a new {@code claim_id}, and every later write requires it: a run that lost its lease
 * cannot finish, retry or revive a job another run now holds.
 */
@ApplicationScoped
public class JobClaimer {

    /** Due: pending and its time came, or running for a worker whose lease ended (crashed or stalled). */
    private static final String READY =
            "((j.status = 'PENDING' AND j.run_at <= now()) OR (j.status = 'RUNNING' AND j.locked_until < now()))";

    @Inject
    EntityManager em;

    /** The advisory lock that claims of a type shared among accounts take, one at a time (hashtextextended). */
    public static String claimLockKey(String type) {
        return "cetus.jobs.claim:" + type;
    }

    /** {@link #claim(String, Map, int, Duration, Map)} with no type shared among accounts. */
    @Transactional(Transactional.TxType.REQUIRES_NEW)
    public List<JobEntity> claim(String workerId, Map<String, Integer> limits, int total, Duration lease) {
        return claim(workerId, limits, total, lease, Map.of());
    }

    /**
     * Claims up to {@code limits.get(type)} ready jobs of each type, oldest first, and at most {@code total} in all.
     * Types not in {@code limits} are not claimed.
     *
     * <p>A type in {@code accountLimits} shares its slots among the accounts of its jobs instead: it claims first
     * the jobs of the accounts with the fewest of the type running, so an account's backlog cannot hold back
     * another's job, yet an account alone still takes every slot. No account runs more than
     * {@code accountLimits.get(type)} of the type at once; jobs without an account are never held back. The cap
     * holds with several workers too: claims of a shared type run one at a time, so each counts the jobs the previous
     * one took. A claim reads only the first jobs of each account waiting, so its cost follows the number of those
     * accounts, not the length of their queues.
     *
     * <p>When {@code total} cuts, it keeps the oldest jobs across types; within a shared type, the first in its
     * fair order.
     */
    @Transactional(Transactional.TxType.REQUIRES_NEW)
    @SuppressWarnings("unchecked")
    public List<JobEntity> claim(
            String workerId,
            Map<String, Integer> limits,
            int total,
            Duration lease,
            Map<String, Integer> accountLimits) {
        List<Map.Entry<String, Integer>> wanted =
                limits.entrySet().stream().filter(e -> e.getValue() > 0).toList();
        if (wanted.isEmpty() || total <= 0) {
            return List.of();
        }
        // A claim of a shared type counts the jobs each account runs: the claims of other workers must have
        // committed, or two of them would each see room under an account's limit and both take it. Claims of the
        // type wait for each other, in type order so two never wait on each other; each lock is held until commit,
        // and the claim's statement below then reads what the previous claim did.
        wanted.stream()
                .map(Map.Entry::getKey)
                .filter(type -> accountLimits.getOrDefault(type, 0) > 0)
                .sorted()
                .forEach(type -> em.createNativeQuery("SELECT 1 FROM pg_advisory_xact_lock(hashtextextended(:key, 0))")
                        .setParameter("key", claimLockKey(type))
                        .getSingleResult());
        // One row per type: (:type0, :limit0, :account0)...; per_account 0 is a type not shared among accounts.
        String values = IntStream.range(0, wanted.size())
                .mapToObj(i ->
                        "(CAST(:type" + i + " AS text), CAST(:limit" + i + " AS int), CAST(:account" + i + " AS int))")
                .collect(Collectors.joining(", "));
        Query query = em.createNativeQuery("""
                        WITH RECURSIVE limits(job_type, max_jobs, per_account) AS (VALUES %s),
                        plain AS (
                            SELECT ready.id, ready.run_at
                            FROM limits
                            CROSS JOIN LATERAL (
                                SELECT j.id, j.run_at FROM billing.jobs j
                                WHERE j.job_type = limits.job_type AND %s
                                ORDER BY j.run_at
                                LIMIT limits.max_jobs
                                FOR UPDATE SKIP LOCKED) ready
                            WHERE limits.per_account = 0),
                        busy AS (
                            SELECT b.job_type, b.account_id, count(*) AS running FROM billing.jobs b
                            WHERE b.status = 'RUNNING' AND b.locked_until >= now() AND b.account_id IS NOT NULL
                              AND b.job_type IN (SELECT job_type FROM limits WHERE per_account > 0)
                            GROUP BY b.job_type, b.account_id),
                        -- The accounts with jobs of each shared type, read by jumping from one to the next in
                        -- idx_jobs_waiting_account: one index probe per account, however long its queue.
                        accounts AS (
                            SELECT limits.job_type, first.account_id
                            FROM limits
                            CROSS JOIN LATERAL (
                                SELECT j.account_id FROM billing.jobs j
                                WHERE j.job_type = limits.job_type AND j.status IN ('PENDING', 'RUNNING')
                                  AND j.account_id IS NOT NULL
                                ORDER BY j.account_id
                                LIMIT 1) first
                            WHERE limits.per_account > 0
                            UNION ALL
                            SELECT accounts.job_type, next.account_id
                            FROM accounts
                            CROSS JOIN LATERAL (
                                SELECT j.account_id FROM billing.jobs j
                                WHERE j.job_type = accounts.job_type AND j.status IN ('PENDING', 'RUNNING')
                                  AND j.account_id > accounts.account_id
                                ORDER BY j.account_id
                                LIMIT 1) next),
                        -- The jobs that can still run, a few per account: only the first ones in its queue fit
                        -- under its limit, so the rest are never read. load: the jobs the account would have
                        -- running with this one, its place in the fair order. Jobs without an account count 1.
                        waiting AS MATERIALIZED (
                            SELECT queued.id, accounts.job_type, queued.run_at,
                                   coalesce(busy.running, 0)
                                       + row_number() OVER (
                                           PARTITION BY accounts.job_type, accounts.account_id
                                           ORDER BY queued.run_at, queued.id) AS load
                            FROM accounts
                            JOIN limits ON limits.job_type = accounts.job_type
                            LEFT JOIN busy ON busy.job_type = accounts.job_type AND busy.account_id = accounts.account_id
                            CROSS JOIN LATERAL (
                                SELECT j.id, j.run_at FROM billing.jobs j
                                WHERE j.job_type = accounts.job_type AND j.account_id = accounts.account_id AND %s
                                ORDER BY j.run_at, j.id
                                LIMIT greatest(least(limits.per_account - coalesce(busy.running, 0), limits.max_jobs), 0)) queued
                            UNION ALL
                            SELECT queued.id, limits.job_type, queued.run_at, 1
                            FROM limits
                            CROSS JOIN LATERAL (
                                SELECT j.id, j.run_at FROM billing.jobs j
                                WHERE j.job_type = limits.job_type AND j.account_id IS NULL AND %s
                                -- account_id first, though always null, so the planner walks idx_jobs_waiting_account
                                -- instead of filtering every job of the type in run_at order.
                                ORDER BY j.account_id, j.run_at, j.id
                                LIMIT limits.max_jobs) queued
                            WHERE limits.per_account > 0),
                        fair AS (
                            SELECT chosen.id, chosen.job_type, chosen.load, chosen.run_at
                            FROM limits
                            CROSS JOIN LATERAL (
                                SELECT j.id, j.job_type, w.load, w.run_at
                                FROM waiting w JOIN billing.jobs j ON j.id = w.id
                                -- Due again on j itself: the lock checks the row anew only against j's conditions,
                                -- and another worker may have claimed it since waiting was read.
                                WHERE w.job_type = limits.job_type AND w.load <= limits.per_account AND %s
                                ORDER BY w.load, w.run_at, w.id
                                LIMIT limits.max_jobs
                                FOR UPDATE OF j SKIP LOCKED) chosen
                            WHERE limits.per_account > 0),
                        -- The k-th job of a shared type in its fair order takes the k-th oldest run_at among them:
                        -- the cut by the total then ranks the types by age as before, and keeps the fair order
                        -- within each.
                        ranked AS (
                            SELECT f.id, t.run_at, f.k
                            FROM (SELECT id, job_type,
                                         row_number() OVER (PARTITION BY job_type ORDER BY load, run_at, id) AS k
                                  FROM fair) f
                            JOIN (SELECT job_type, run_at,
                                         row_number() OVER (PARTITION BY job_type ORDER BY run_at, id) AS k
                                  FROM fair) t USING (job_type, k)),
                        -- k breaks a tie on run_at: within a shared type, the fair order.
                        picked AS (
                            SELECT ready.id
                            FROM (SELECT id, run_at, 0 AS k FROM plain UNION ALL SELECT id, run_at, k FROM ranked) ready
                            ORDER BY ready.run_at, ready.k, ready.id
                            LIMIT :total)
                        UPDATE billing.jobs
                        SET status = 'RUNNING', attempts = attempts + 1, locked_by = :worker,
                            claim_id = gen_random_uuid(), locked_until = now() + make_interval(secs => :lease), updated_at = now()
                        WHERE id IN (SELECT id FROM picked)
                        RETURNING *
                        """.formatted(values, READY, READY, READY, READY), JobEntity.class)
                .setParameter("worker", workerId)
                .setParameter("lease", (double) lease.toSeconds())
                .setParameter("total", total);
        for (int i = 0; i < wanted.size(); i++) {
            String type = wanted.get(i).getKey();
            int perAccount = accountLimits.getOrDefault(type, 0);
            if (perAccount < 0) {
                throw new IllegalArgumentException("Negative account limit for " + type);
            }
            query.setParameter("type" + i, type);
            query.setParameter("limit" + i, wanted.get(i).getValue());
            query.setParameter("account" + i, perAccount);
        }
        return query.getResultList();
    }

    /**
     * How long until the next job of the types is due: a pending one at its {@code run_at}, a running one when its
     * lease ends. Negative when one already is; empty when the types have none.
     */
    @Transactional(Transactional.TxType.REQUIRES_NEW)
    public Optional<Duration> untilNextDue(Collection<String> types) {
        if (types.isEmpty()) {
            return Optional.empty();
        }
        Object millis = em.createNativeQuery("""
                        SELECT EXTRACT(EPOCH FROM min(CASE WHEN status = 'PENDING' THEN run_at ELSE locked_until END)
                            - now()) * 1000
                        FROM billing.jobs
                        WHERE status IN ('PENDING', 'RUNNING') AND job_type IN (:types)
                        """).setParameter("types", types).getSingleResult();
        return Optional.ofNullable((Number) millis).map(value -> Duration.ofMillis(value.longValue()));
    }

    /** What became of a failed run. */
    public enum Failure {
        /** Pending again, after a backoff. */
        RETRY,
        /** Out of attempts. */
        DEAD,
        /** The run no longer held the job: its lease expired and another worker claimed it. Nothing changed. */
        LOST
    }

    /** @return false if the run no longer held the job, and nothing changed */
    @Transactional(Transactional.TxType.REQUIRES_NEW)
    public boolean done(JobEntity job) {
        return em.createNativeQuery("""
                        UPDATE billing.jobs SET status = 'DONE', locked_until = NULL, updated_at = now()
                        WHERE id = :id AND status = 'RUNNING' AND claim_id = :claim
                        """)
                        .setParameter("id", job.id)
                        .setParameter("claim", job.claimId)
                        .executeUpdate()
                > 0;
    }

    /** Schedules a retry with exponential backoff, or marks the job DEAD once the row's attempts run out. */
    @Transactional(Transactional.TxType.REQUIRES_NEW)
    @SuppressWarnings("unchecked")
    public Failure fail(JobEntity job, String error) {
        List<String> status = em.createNativeQuery("""
                        UPDATE billing.jobs
                        SET status = CASE WHEN attempts >= max_attempts THEN 'DEAD' ELSE 'PENDING' END,
                            last_error = :error, locked_until = NULL,
                            run_at = now() + make_interval(secs => least(3600, power(2, attempts) * 5)),
                            updated_at = now()
                        WHERE id = :id AND status = 'RUNNING' AND claim_id = :claim
                        RETURNING status
                        """)
                .setParameter("error", truncate(error))
                .setParameter("id", job.id)
                .setParameter("claim", job.claimId)
                .getResultList();
        if (status.isEmpty()) {
            return Failure.LOST;
        }
        return "DEAD".equals(status.getFirst()) ? Failure.DEAD : Failure.RETRY;
    }

    /**
     * Marks the job DEAD without further attempts: retrying cannot fix the error.
     *
     * @return false if the run no longer held the job, and nothing changed
     */
    @Transactional(Transactional.TxType.REQUIRES_NEW)
    public boolean kill(JobEntity job, String error) {
        return em.createNativeQuery("""
                        UPDATE billing.jobs
                        SET status = 'DEAD', last_error = :error, locked_until = NULL, updated_at = now()
                        WHERE id = :id AND status = 'RUNNING' AND claim_id = :claim
                        """)
                        .setParameter("error", truncate(error))
                        .setParameter("id", job.id)
                        .setParameter("claim", job.claimId)
                        .executeUpdate()
                > 0;
    }

    /**
     * Re-runs the job later without counting it as a failure (e.g. DIAN still processing).
     *
     * @return false if the run no longer held the job, and nothing changed
     */
    @Transactional(Transactional.TxType.REQUIRES_NEW)
    public boolean reschedule(JobEntity job, Duration delay) {
        return em.createNativeQuery("""
                        UPDATE billing.jobs
                        SET status = 'PENDING', attempts = attempts - 1, locked_until = NULL,
                            run_at = now() + make_interval(secs => :delay), updated_at = now()
                        WHERE id = :id AND status = 'RUNNING' AND claim_id = :claim
                        """)
                        .setParameter("delay", (double) delay.toSeconds())
                        .setParameter("id", job.id)
                        .setParameter("claim", job.claimId)
                        .executeUpdate()
                > 0;
    }

    /**
     * Pushes the lease of a running job forward, so a run slower than the lease is not claimed again.
     *
     * @return false if the run no longer held the job
     */
    @Transactional(Transactional.TxType.REQUIRES_NEW)
    public boolean extend(JobEntity job, Duration lease) {
        return em.createNativeQuery("""
                        UPDATE billing.jobs SET locked_until = now() + make_interval(secs => :lease)
                        WHERE id = :id AND status = 'RUNNING' AND claim_id = :claim
                        """)
                        .setParameter("lease", (double) lease.toSeconds())
                        .setParameter("id", job.id)
                        .setParameter("claim", job.claimId)
                        .executeUpdate()
                > 0;
    }

    private static String truncate(String error) {
        if (error == null) {
            return null;
        }
        return error.length() > 2000 ? error.substring(0, 2000) : error;
    }
}
