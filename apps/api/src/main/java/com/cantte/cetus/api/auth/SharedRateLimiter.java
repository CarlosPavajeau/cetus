package com.cantte.cetus.api.auth;

import com.cantte.cetus.cache.LocalRateLimiter;
import com.cantte.cetus.cache.RateLimiter;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.quarkus.arc.InjectableInstance;
import io.quarkus.redis.datasource.ReactiveRedisDataSource;
import io.smallrye.mutiny.Uni;
import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Alternative;
import jakarta.inject.Inject;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

/**
 * The API's rate limits, in Valkey when it is configured so every replica takes from the same buckets. Without it,
 * or while it fails, each replica counts in its own memory: requests are never refused because Valkey is down, and
 * a failure pauses Valkey for a while so requests do not wait for its timeout one after another. After the pause a
 * single request probes Valkey; the others keep counting in memory until it answers.
 */
@Alternative
@Priority(1)
@ApplicationScoped
public class SharedRateLimiter implements RateLimiter {

    static final String KEY_PREFIX = "cetus:rate-limit:";

    private static final Logger LOG = Logger.getLogger(SharedRateLimiter.class);

    /**
     * The token bucket of LocalRateLimiter, atomic in Valkey and on its clock, so the replicas' clocks do not matter.
     * KEYS[1] the bucket; ARGV the refill per second and the burst. Returns the microseconds to wait, 0 when a
     * token was taken. The bucket expires once it would be full again: an absent bucket is a full one.
     */
    private static final String TOKEN_BUCKET = """
            local rate = tonumber(ARGV[1])
            local burst = tonumber(ARGV[2])
            local limits = ARGV[1] .. '/' .. ARGV[2]
            local time = redis.call('TIME')
            local now = tonumber(time[1]) * 1000000 + tonumber(time[2])
            local bucket = redis.call('HMGET', KEYS[1], 'tokens', 'at', 'limits')
            local tokens = burst
            if bucket[3] == limits then
              tokens = math.min(burst, tonumber(bucket[1]) + (now - tonumber(bucket[2])) / 1000000 * rate)
            end
            local wait = 0
            if tokens >= 1 then
              tokens = tokens - 1
            else
              wait = math.ceil((1 - tokens) / rate * 1000000)
            end
            redis.call('HSET', KEYS[1], 'tokens', string.format('%.17g', tokens), 'at', string.format('%.17g', now), 'limits', limits)
            redis.call('PEXPIRE', KEYS[1], math.ceil((burst - tokens) / rate * 1000) + 1000)
            return wait
            """;

    /** Takes one token from a bucket in the shared store; emits the microseconds to wait, 0 when it took one. */
    @FunctionalInterface
    interface Store {
        Uni<Long> take(String key, Limits limits);
    }

    private final LocalRateLimiter local;
    private final Store store;
    private final Duration timeout;
    private final Duration pause;
    private final Counter fallbacks;

    /** A pause after a failure: Valkey is skipped until then (System.nanoTime). Each failure makes a new one. */
    private record Pause(long until) {}

    /** The pause in force; null while Valkey answers. */
    private final AtomicReference<Pause> paused = new AtomicReference<>();

    @Inject
    public SharedRateLimiter(
            LocalRateLimiter local,
            InjectableInstance<ReactiveRedisDataSource> valkey,
            @ConfigProperty(name = "cetus.rate-limit.valkey.timeout") Duration timeout,
            @ConfigProperty(name = "cetus.rate-limit.valkey.pause") Duration pause,
            MeterRegistry meters) {
        // Inactive while quarkus.redis.hosts is unset.
        this(local, valkey.getHandle().getBean().isActive() ? valkey(valkey.get()) : null, timeout, pause, meters);
    }

    SharedRateLimiter(LocalRateLimiter local, Store store, Duration timeout, Duration pause, MeterRegistry meters) {
        this.local = local;
        this.store = store;
        this.timeout = timeout;
        this.pause = pause;
        this.fallbacks = Counter.builder("cetus.rate-limit.fallbacks")
                .description("Rate limit checks counted in the replica's memory because Valkey failed")
                .register(meters);
    }

    static Store valkey(ReactiveRedisDataSource valkey) {
        return (key, limits) -> valkey.execute(
                        "EVAL",
                        TOKEN_BUCKET,
                        "1",
                        key,
                        Double.toString(limits.ratePerSecond()),
                        Integer.toString(limits.burst()))
                .map(response -> response.toLong());
    }

    /** Whether the buckets are in Valkey, rather than in this replica's memory only. */
    boolean shared() {
        return store != null;
    }

    @Override
    public Optional<Duration> acquire(String bucket, Limits limits) {
        // A bucket that never refills never expires either: it stays in memory, as in LocalRateLimiter.
        if (store == null || limits.ratePerSecond() <= 0) {
            return local.acquire(bucket, limits);
        }
        Pause seen = paused.get();
        if (seen != null) {
            long now = System.nanoTime();
            Pause probe = new Pause(now + pause.toNanos());
            // Only the first request after the pause probes Valkey; it pauses it again meanwhile.
            if (now - seen.until() < 0 || !paused.compareAndSet(seen, probe)) {
                return local.acquire(bucket, limits);
            }
            seen = probe;
        }
        try {
            long waitMicros = store.take(KEY_PREFIX + bucket, limits).await().atMost(timeout);
            // Ends only the pause this call saw: a failure since then made a newer one, which stays.
            paused.compareAndSet(seen, null);
            return waitMicros > 0 ? Optional.of(Duration.ofNanos(waitMicros * 1_000)) : Optional.empty();
        } catch (RuntimeException e) {
            paused.set(new Pause(System.nanoTime() + pause.toNanos()));
            fallbacks.increment();
            LOG.warnf(e, "Valkey failed; the rate limits count in this replica's memory for %s", pause);
            return local.acquire(bucket, limits);
        }
    }
}
