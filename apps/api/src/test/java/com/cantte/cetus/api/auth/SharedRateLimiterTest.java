package com.cantte.cetus.api.auth;

import static org.assertj.core.api.Assertions.assertThat;

import com.cantte.cetus.api.support.ValkeyResource;
import com.cantte.cetus.cache.LocalRateLimiter;
import com.cantte.cetus.cache.RateLimiter;
import com.cantte.cetus.cache.RateLimiter.Limits;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.quarkus.redis.datasource.ReactiveRedisDataSource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.smallrye.mutiny.Uni;
import jakarta.inject.Inject;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/** The rate limits in Valkey: every replica takes from the same buckets. */
@QuarkusTest
@TestProfile(SharedRateLimiterTest.WithValkey.class)
class SharedRateLimiterTest {

    public static class WithValkey implements QuarkusTestProfile {
        @Override
        public List<TestResourceEntry> testResources() {
            return List.of(new TestResourceEntry(ValkeyResource.class));
        }
    }

    private static final Limits LIMITS = new Limits(2, 3);
    private static final Duration TIMEOUT = Duration.ofSeconds(1);
    private static final Duration PAUSE = Duration.ofSeconds(10);

    @Inject
    RateLimiter injected;

    @Inject
    ReactiveRedisDataSource valkey;

    @Test
    void theApplicationCountsInValkeyWhenItIsConfigured() {
        assertThat(injected).isInstanceOf(SharedRateLimiter.class);
        assertThat(((SharedRateLimiter) injected).shared()).isTrue();
    }

    @Test
    void allowsTheBurstThenAsksToWaitForTheNextToken() {
        RateLimiter limiter = replica();
        String bucket = bucket();

        for (int i = 0; i < 3; i++) {
            assertThat(limiter.acquire(bucket, LIMITS)).isEmpty();
        }
        Optional<Duration> wait = limiter.acquire(bucket, LIMITS);
        assertThat(wait)
                .hasValueSatisfying(
                        duration -> assertThat(duration).isPositive().isLessThanOrEqualTo(Duration.ofMillis(500)));
        assertThat(limiter.acquire(bucket(), LIMITS)).isEmpty();
    }

    @Test
    void twoReplicasShareTheSameBucket() {
        RateLimiter first = replica();
        RateLimiter second = replica();
        String bucket = bucket();

        assertThat(first.acquire(bucket, LIMITS)).isEmpty();
        assertThat(second.acquire(bucket, LIMITS)).isEmpty();
        assertThat(first.acquire(bucket, LIMITS)).isEmpty();

        assertThat(second.acquire(bucket, LIMITS)).isPresent();
    }

    @Test
    void aBucketRefillsWithTime() throws InterruptedException {
        RateLimiter limiter = replica();
        String bucket = bucket();
        Limits fast = new Limits(20, 1);

        assertThat(limiter.acquire(bucket, fast)).isEmpty();
        assertThat(limiter.acquire(bucket, fast)).isPresent();
        Thread.sleep(60);

        assertThat(limiter.acquire(bucket, fast)).isEmpty();
    }

    @Test
    void newLimitsStartTheBucketOverFull() {
        RateLimiter limiter = replica();
        String bucket = bucket();
        for (int i = 0; i < 3; i++) {
            limiter.acquire(bucket, LIMITS);
        }
        assertThat(limiter.acquire(bucket, LIMITS)).isPresent();

        assertThat(limiter.acquire(bucket, new Limits(2, 4))).isEmpty();
    }

    @Test
    void aBucketExpiresOnceItWouldHaveRefilled() {
        RateLimiter limiter = replica();
        String bucket = bucket();

        limiter.acquire(bucket, LIMITS);

        long ttl =
                valkey.key().pttl(SharedRateLimiter.KEY_PREFIX + bucket).await().indefinitely();
        // One token to refill at 2 a second is 500 ms, plus the margin of a second.
        assertThat(ttl).isBetween(1L, 1_500L);
    }

    @Test
    void whenValkeyFailsTheReplicaCountsInMemoryForThePause() {
        MeterRegistry meters = new SimpleMeterRegistry();
        var failing = new SharedRateLimiter(
                new LocalRateLimiter(),
                (key, limits) -> Uni.createFrom().failure(new IllegalStateException("Valkey is down")),
                TIMEOUT,
                PAUSE,
                meters);
        String bucket = bucket();

        for (int i = 0; i < 3; i++) {
            assertThat(failing.acquire(bucket, LIMITS)).isEmpty();
        }
        assertThat(failing.acquire(bucket, LIMITS)).isPresent();
        // The first failure pauses Valkey: the next requests do not wait for it again.
        assertThat(meters.counter("cetus.rate-limit.fallbacks").count()).isEqualTo(1);
    }

    @Test
    void aSlowValkeyCountsAsDown() {
        MeterRegistry meters = new SimpleMeterRegistry();
        var slow = new SharedRateLimiter(
                new LocalRateLimiter(),
                (key, limits) -> Uni.createFrom().item(0L).onItem().delayIt().by(Duration.ofSeconds(5)),
                Duration.ofMillis(50),
                PAUSE,
                meters);

        long started = System.nanoTime();
        assertThat(slow.acquire(bucket(), LIMITS)).isEmpty();

        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(1));
        assertThat(meters.counter("cetus.rate-limit.fallbacks").count()).isEqualTo(1);
    }

    @Test
    void afterThePauseTheReplicaTriesValkeyAgain() {
        MeterRegistry meters = new SimpleMeterRegistry();
        var calls = new AtomicInteger();
        var flaky = new SharedRateLimiter(
                new LocalRateLimiter(),
                (key, limits) -> calls.incrementAndGet() == 1
                        ? Uni.createFrom().failure(new IllegalStateException("Valkey is down"))
                        : Uni.createFrom().item(0L),
                TIMEOUT,
                Duration.ZERO,
                meters);

        flaky.acquire(bucket(), LIMITS);
        flaky.acquire(bucket(), LIMITS);

        assertThat(calls.get()).isEqualTo(2);
    }

    @Test
    void afterThePauseOnlyOneRequestAsksValkeyWhileItIsDown() throws InterruptedException {
        var calls = new AtomicInteger();
        var concurrent = new AtomicReference<Optional<Duration>>();
        var limiter = new AtomicReference<SharedRateLimiter>();
        limiter.set(new SharedRateLimiter(
                new LocalRateLimiter(),
                (key, limits) -> {
                    if (calls.incrementAndGet() == 2) {
                        // Another request arrives while this one is probing Valkey.
                        concurrent.set(limiter.get().acquire(bucket(), LIMITS));
                    }
                    return Uni.createFrom().failure(new IllegalStateException("Valkey is down"));
                },
                TIMEOUT,
                // Long enough that the nested request lands inside the new pause even on a slow runner.
                Duration.ofMillis(500),
                new SimpleMeterRegistry()));

        limiter.get().acquire(bucket(), LIMITS);
        Thread.sleep(510);
        limiter.get().acquire(bucket(), LIMITS);

        assertThat(calls.get()).isEqualTo(2);
        assertThat(concurrent.get()).isEmpty();
    }

    @Test
    void aSuccessThatStartedBeforeAFailureDoesNotEndItsPause() {
        var calls = new AtomicInteger();
        var limiter = new AtomicReference<SharedRateLimiter>();
        limiter.set(new SharedRateLimiter(
                new LocalRateLimiter(),
                (key, limits) -> {
                    int call = calls.incrementAndGet();
                    if (call == 1) {
                        // While this call is in flight, another one fails and pauses Valkey.
                        limiter.get().acquire(bucket(), LIMITS);
                        return Uni.createFrom().item(0L);
                    }
                    return Uni.createFrom().failure(new IllegalStateException("Valkey is down"));
                },
                TIMEOUT,
                PAUSE,
                new SimpleMeterRegistry()));

        limiter.get().acquire(bucket(), LIMITS);
        limiter.get().acquire(bucket(), LIMITS);

        assertThat(calls.get()).isEqualTo(2);
    }

    @Test
    void aBucketThatNeverRefillsStaysInMemory() {
        var calls = new AtomicInteger();
        var limiter = new SharedRateLimiter(
                new LocalRateLimiter(),
                (key, limits) -> {
                    calls.incrementAndGet();
                    return Uni.createFrom().item(0L);
                },
                TIMEOUT,
                PAUSE,
                new SimpleMeterRegistry());
        String bucket = bucket();
        Limits once = new Limits(0, 1);

        assertThat(limiter.acquire(bucket, once)).isEmpty();
        assertThat(limiter.acquire(bucket, once)).isPresent();
        assertThat(calls.get()).isZero();
    }

    private SharedRateLimiter replica() {
        return new SharedRateLimiter(
                new LocalRateLimiter(), SharedRateLimiter.valkey(valkey), TIMEOUT, PAUSE, new SimpleMeterRegistry());
    }

    private static String bucket() {
        return "test:" + UUID.randomUUID();
    }
}
