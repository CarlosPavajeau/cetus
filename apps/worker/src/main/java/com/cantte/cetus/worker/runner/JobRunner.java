package com.cantte.cetus.worker.runner;

import com.cantte.cetus.jobs.JobClaimer;
import com.cantte.cetus.jobs.JobTraces;
import com.cantte.cetus.persistence.entity.JobEntity;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.context.Scope;
import io.quarkus.arc.Arc;
import io.quarkus.arc.ManagedContext;
import io.quarkus.runtime.ShutdownEvent;
import io.quarkus.scheduler.Scheduled;
import io.quarkus.scheduler.Scheduler;
import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.eclipse.microprofile.config.Config;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;
import org.jboss.logging.MDC;

/**
 * Claims ready jobs and runs up to {@code cetus.jobs.concurrency} of them at once: most of a job is waiting on
 * the DIAN, S3 or the database, so several overlap their waits on a single CPU. Safe to run on many replicas
 * (the claim skips rows another worker locked).
 *
 * <p>Each type also has its own limit, {@code cetus.jobs.limit.<TYPE>} (default: the total), so one type
 * cannot take every slot: a slow or unreachable DIAN holds at most its documents' slots while emails and
 * webhooks keep going, CPU-heavy deliveries (PDFs) leave room for the documents customers wait for, and no
 * type pushes a provider past its rate limit.
 *
 * <p>A type with {@code cetus.jobs.account-limit.<TYPE>} shares its slots among accounts (JobClaimer): the account
 * with the fewest of the type running goes first, and none runs more than that limit at once.
 *
 * <p>Each job runs on a virtual thread of its own. Since Java 24 (JEP 491) one that waits inside a
 * {@code synchronized} block no longer pins its carrier thread, the only one with one vCPU. The semaphores,
 * not the threads, set how many jobs run at once, so raising the limits needs no pool to resize.
 *
 * <p>It claims when woken: by {@link JobListener} as soon as a job is enqueued, when a running job ends (so a
 * backlog drains without waiting), and by the poll, which also picks up delayed jobs, retries and expired
 * leases.
 */
@ApplicationScoped
public class JobRunner {

    private static final Logger LOG = Logger.getLogger(JobRunner.class);
    private static final Duration SHUTDOWN_GRACE = Duration.ofSeconds(30);
    private static final List<String> OUTCOMES = List.of("done", "retry", "dead", "stale");
    private static final Duration[] DURATION_BUCKETS = {
        Duration.ofMillis(100),
        Duration.ofMillis(500),
        Duration.ofSeconds(1),
        Duration.ofSeconds(5),
        Duration.ofSeconds(30),
        Duration.ofSeconds(60)
    };

    private final String workerId = "worker-" + UUID.randomUUID();
    private final ReentrantLock claiming = new ReentrantLock();
    private final AtomicBoolean wakeRequested = new AtomicBoolean();

    @Inject
    JobClaimer claimer;

    @Inject
    Instance<JobHandler> handlerInstances;

    @Inject
    Config config;

    @Inject
    Tracer tracer;

    @Inject
    Scheduler scheduler;

    @Inject
    MeterRegistry meters;

    @ConfigProperty(name = "cetus.jobs.concurrency")
    int concurrency;

    @ConfigProperty(name = "cetus.jobs.lease")
    Duration lease;

    @ConfigProperty(name = "cetus.jobs.idle-poll-max")
    Duration idlePollMax;

    /**
     * Whether new jobs wake the runner now (JobListener connected), so polls only look for delayed jobs and expired
     * leases. While the listener reconnects, every poll claims as usual.
     */
    private volatile BooleanSupplier listening = () -> false;
    /** {@link System#nanoTime()} until which polls skip: the last empty claim found nothing due before it. */
    private volatile long idleUntil = System.nanoTime();

    private Semaphore slots;
    /** Free slots of each job type; only types with a handler are claimed. */
    private final Map<String, Semaphore> typeSlots = new HashMap<>();
    /** The most jobs of a type one account runs at once, for the types shared among accounts. */
    private final Map<String, Integer> accountLimits = new HashMap<>();

    private ExecutorService executor;
    private ScheduledExecutorService heartbeats;
    private ExecutorService beats;
    /** How long each type may keep asking to run later, from its creation, before it gives up. */
    private final Map<String, Duration> deadlines = new HashMap<>();

    private volatile boolean stopping;
    private Map<String, JobHandler> handlers;

    @PostConstruct
    void init() {
        slots = new Semaphore(concurrency);
        executor = Executors.newThreadPerTaskExecutor(
                Thread.ofVirtual().name("job-", 0).factory());
        heartbeats = Executors.newSingleThreadScheduledExecutor(
                Thread.ofPlatform().name("job-heartbeat").daemon().factory());
        beats = Executors.newThreadPerTaskExecutor(
                Thread.ofVirtual().name("job-beat-", 0).factory());
        handlers = handlerInstances.stream().collect(Collectors.toMap(JobHandler::type, Function.identity()));
        Map<String, Integer> limits = new TreeMap<>();
        for (String type : handlers.keySet()) {
            int limit = Math.min(
                    concurrency,
                    config.getOptionalValue("cetus.jobs.limit." + type, Integer.class)
                            .orElse(concurrency));
            limits.put(type, limit);
            config.getOptionalValue("cetus.jobs.deadline." + type, Duration.class)
                    .ifPresent(deadline -> deadlines.put(type, deadline));
            typeSlots.put(type, new Semaphore(limit));
            // A type limit of 0 pauses the type: it is not claimed, so it needs no account limit.
            config.getOptionalValue("cetus.jobs.account-limit." + type, Integer.class)
                    .filter(perAccount -> limit > 0)
                    .ifPresent(perAccount -> accountLimits.put(type, Math.clamp(perAccount, 1, limit)));
            // From zero: a counter whose first sample is already 1 shows no increase, and the first dead job
            // would raise no alert. The OpenTelemetry bridge exports a counter only once something is added.
            OUTCOMES.forEach(outcome -> completed(type, outcome).increment(0));
            expired(type).increment(0);
        }
        LOG.infof(
                "Running up to %d jobs at once; per type: %s; per account: %s",
                concurrency, limits, new TreeMap<>(accountLimits));
    }

    @Scheduled(every = "${cetus.jobs.poll-interval}", concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    void poll() {
        if (listening.getAsBoolean() && System.nanoTime() - idleUntil < 0) {
            return;
        }
        wake();
    }

    /** Set by {@link JobListener}: while it listens, idle polls can wait for the next due job. */
    void listening(BooleanSupplier listening) {
        this.listening = listening;
        idleUntil = System.nanoTime();
    }

    /**
     * Claims as many ready jobs as there are free slots and starts them. Never blocks: when another thread is
     * already claiming, it asks that one to go round once more, so no wake-up is lost.
     */
    public void wake() {
        wakeRequested.set(true);
        while (!stopping && wakeRequested.get() && claiming.tryLock()) {
            try {
                while (!stopping && wakeRequested.getAndSet(false)) {
                    claimAndStart();
                }
            } finally {
                claiming.unlock();
            }
        }
    }

    private void claimAndStart() {
        int free = slots.availablePermits();
        if (free == 0) {
            return;
        }
        Map<String, Integer> wanted = new HashMap<>();
        typeSlots.forEach((type, typeFree) -> wanted.put(type, Math.min(free, typeFree.availablePermits())));
        List<JobEntity> jobs;
        try {
            jobs = claimer.claim(workerId, wanted, free, lease, accountLimits);
        } catch (RuntimeException e) {
            LOG.warnf(e, "Could not claim jobs");
            // Whatever woke this claim is still waiting: the next poll tries again instead of the old idle window.
            idleUntil = System.nanoTime();
            return;
        }
        idleUntil = System.nanoTime() + (jobs.isEmpty() ? idleFor().toNanos() : 0);
        for (JobEntity job : jobs) {
            Semaphore typeSlot = typeSlots.get(job.jobType);
            // Only the claiming thread takes permits and running jobs only give them back, so the ones counted
            // before the claim are still there: these never wait.
            slots.acquireUninterruptibly();
            typeSlot.acquireUninterruptibly();
            try {
                executor.execute(() -> {
                    try {
                        runInRequestContext(job);
                    } finally {
                        typeSlot.release();
                        slots.release();
                        wake();
                    }
                });
            } catch (RejectedExecutionException e) {
                // Shutting down: the job stays claimed and runs again when its lease expires.
                typeSlot.release();
                slots.release();
            }
        }
    }

    /**
     * After a claim that found nothing: while listening, a new job wakes the runner at once, so polls can wait for
     * the next delayed job or expired lease, up to {@code cetus.jobs.idle-poll-max} in case a notification is lost.
     */
    private Duration idleFor() {
        if (!listening.getAsBoolean()) {
            return Duration.ZERO;
        }
        try {
            return claimer.untilNextDue(handlers.keySet())
                    .map(due -> due.isNegative() ? Duration.ZERO : due)
                    .filter(due -> due.compareTo(idlePollMax) < 0)
                    .orElse(idlePollMax);
        } catch (RuntimeException e) {
            LOG.warnf(e, "Could not tell when the next job is due; polling as usual");
            return Duration.ZERO;
        }
    }

    /**
     * Each job gets its own request context, as the scheduler gave the poll, so it never shares an EntityManager.
     * Its span is a child of the one that enqueued it, so it follows that trace's sampling decision and every
     * attempt shows up in the same trace.
     */
    private void runInRequestContext(JobEntity job) {
        ManagedContext requestContext = Arc.container().requestContext();
        requestContext.activate();
        Span span = tracer.spanBuilder("job.process")
                .setParent(JobTraces.parent(job.traceContext))
                .setSpanKind(SpanKind.CONSUMER)
                .setAttribute("job.type", job.jobType)
                .setAttribute("cetus.job.id", job.id.toString())
                .setAttribute("cetus.reference.id", String.valueOf(job.referenceId))
                .setAttribute("job.attempt", job.attempts)
                .startSpan();
        MDC.put("cetus.job.id", job.id.toString());
        MDC.put("job.type", job.jobType);
        MDC.put("cetus.reference.id", String.valueOf(job.referenceId));
        try (Scope ignored = span.makeCurrent()) {
            try {
                run(job);
            } catch (RuntimeException e) {
                // run() already recorded the failure; this is a bug in the bookkeeping, and the lease will retry
                // the job.
                LOG.errorf(e, "Job %s (%s) could not be recorded", job.id, job.jobType);
                span.setStatus(StatusCode.ERROR, e.getClass().getSimpleName());
            }
        } finally {
            MDC.clear();
            span.end();
            requestContext.terminate();
        }
    }

    void run(JobEntity job) {
        run(job, lease);
    }

    /** Runs the job, extending its lease every third of {@code lease} while the handler works. */
    void run(JobEntity job, Duration lease) {
        long start = System.nanoTime();
        String outcome = "dead";
        try {
            outcome = attempt(job, lease);
        } finally {
            record(job, outcome, start);
        }
    }

    private String attempt(JobEntity job, Duration lease) {
        JobHandler handler = handlers.get(job.jobType);
        if (handler == null) {
            Span.current().setStatus(StatusCode.ERROR, "No handler");
            return switch (claimer.fail(job, "No handler for job type " + job.jobType)) {
                case RETRY -> "retry";
                case DEAD -> "dead";
                case LOST -> stale(job);
            };
        }
        if (job.attempts > job.maxAttempts) {
            // Only an expired lease is claimed past the last attempt: the job keeps taking its worker down.
            LOG.errorf(
                    "Job %s (%s) claimed again with no attempts left (%d of %d)",
                    job.id, job.jobType, job.attempts, job.maxAttempts);
            return giveUp(handler, job, "Claimed again after its last attempt's lease expired");
        }
        AtomicBoolean lost = new AtomicBoolean();
        long period = Math.max(1, lease.toMillis() / 3);
        // The scheduler only hands each beat to its own thread, so one slow renewal does not hold back the others.
        AtomicBoolean beating = new AtomicBoolean();
        ScheduledFuture<?> heartbeat = heartbeats.scheduleAtFixedRate(
                () -> {
                    if (beating.compareAndSet(false, true)) {
                        beats.execute(() -> {
                            try {
                                beat(job, lease, lost);
                            } finally {
                                beating.set(false);
                            }
                        });
                    }
                },
                period,
                period,
                TimeUnit.MILLISECONDS);
        try {
            ScopedValue.where(JobContext.LOST, lost).call(() -> {
                handler.handle(job);
                return null;
            });
            return claimer.done(job) ? "done" : stale(job);
        } catch (JobLost e) {
            return stale(job);
        } catch (RetryLater retry) {
            Duration deadline = deadlines.get(job.jobType);
            if (deadline != null && job.createdAt.plus(deadline).isBefore(OffsetDateTime.now())) {
                LOG.errorf("Job %s (%s) still waiting after %s, giving up", job.id, job.jobType, deadline);
                expired(job.jobType).increment();
                return giveUp(handler, job, "Still waiting after " + deadline + ": " + retry.getMessage());
            }
            return claimer.reschedule(job, retry.delay()) ? "retry" : stale(job);
        } catch (GiveUp giveUp) {
            LOG.errorf(
                    "Job %s (%s) failed permanently on attempt %d, not retrying: %s",
                    job.id, job.jobType, job.attempts, giveUp.getMessage());
            return giveUp(handler, job, giveUp.getMessage());
        } catch (Exception e) {
            LOG.warnf(e, "Job %s (%s) failed on attempt %d", job.id, job.jobType, job.attempts);
            String error = e.getClass().getSimpleName() + ": " + e.getMessage();
            // Only the type: messages can carry customer data, and the log above already has them.
            Span.current().setStatus(StatusCode.ERROR, e.getClass().getSimpleName());
            return switch (claimer.fail(job, error)) {
                case RETRY -> "retry";
                case DEAD -> {
                    LOG.errorf("Job %s (%s) is dead after %d attempts", job.id, job.jobType, job.attempts);
                    handler.onDead(job, error);
                    yield "dead";
                }
                case LOST -> stale(job);
            };
        } finally {
            heartbeat.cancel(false);
        }
    }

    private String giveUp(JobHandler handler, JobEntity job, String reason) {
        if (!claimer.kill(job, reason)) {
            return stale(job);
        }
        Span.current().setStatus(StatusCode.ERROR, "Gave up");
        handler.onDead(job, reason);
        return "dead";
    }

    /** The run lost its job to another one, which records the outcome: this one writes nothing. */
    private static String stale(JobEntity job) {
        LOG.warnf(
                "Job %s (%s) was claimed again while attempt %d ran; its outcome is left to the new run",
                job.id, job.jobType, job.attempts);
        return "stale";
    }

    private void beat(JobEntity job, Duration lease, AtomicBoolean lost) {
        if (lost.get()) {
            return;
        }
        try {
            if (!claimer.extend(job, lease)) {
                lost.set(true);
            }
        } catch (RuntimeException e) {
            // The lease still runs; the next beat tries again.
            LOG.warnf(e, "Could not extend the lease of job %s (%s)", job.id, job.jobType);
        }
    }

    private void record(JobEntity job, String outcome, long start) {
        completed(job.jobType, outcome).increment();
        Timer.builder("cetus.jobs.duration")
                .tag("job.type", job.jobType)
                .serviceLevelObjectives(DURATION_BUCKETS)
                .register(meters)
                .record(Duration.ofNanos(System.nanoTime() - start));
    }

    private Counter completed(String type, String outcome) {
        return Counter.builder("cetus.jobs.completed")
                .tag("job.type", type)
                .tag("outcome", outcome)
                .register(meters);
    }

    /** Jobs that gave up because they kept asking to run later past their type's deadline. */
    private Counter expired(String type) {
        return Counter.builder("cetus.jobs.expired").tag("job.type", type).register(meters);
    }

    /** No job running in this worker. */
    boolean idle() {
        return slots.availablePermits() == concurrency;
    }

    /**
     * Stops claiming and gives the running jobs a moment to finish. One still running when the worker stops is
     * claimed again once its lease expires, as after a crash.
     *
     * <p>Pauses the scheduler first: it runs on Quarkus' managed executor, which ignores its shutdown, so its
     * triggers keep firing until the JVM exits, after Hibernate has closed and while OpenTelemetry flushes. A
     * poll then would create a new runner, as the application context is gone, and fail to claim.
     */
    void stop(@Observes ShutdownEvent event) throws InterruptedException {
        scheduler.pause();
        stopping = true;
        executor.shutdown();
        if (!executor.awaitTermination(SHUTDOWN_GRACE.toSeconds(), TimeUnit.SECONDS)) {
            LOG.warnf(
                    "%d jobs still running at shutdown; they will be retried when their lease expires",
                    concurrency - slots.availablePermits());
        }
        heartbeats.shutdown();
        beats.shutdown();
    }
}
