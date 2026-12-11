package com.cantte.cetus.api.auth;

import com.cantte.cetus.cache.Cache;
import com.cantte.cetus.cache.Caches;
import com.cantte.cetus.cache.RateLimiter;
import com.cantte.cetus.cache.RateLimiter.Limits;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.time.Duration;
import java.util.Optional;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * A token bucket per client address that only refused keys take from: {@code burst} 401s at once, refilled at
 * {@code per-minute}. Past it, the address gets 429 with Retry-After before its key is looked up, so a flood of
 * random keys from one address stops costing queries. It needs the client's real address, which the API knows only
 * while EdgeGuard enforces its secret; until then every caller would share the proxy's bucket, so it does nothing.
 * The bucket is shared by the replicas (SharedRateLimiter); the block is not: another replica pays one lookup before
 * its own refusal finds the bucket empty and blocks the address there too.
 */
@ApplicationScoped
public class UnauthorizedLimiter {

    private final Limits limits;
    private final RateLimiter buckets;

    /** Until when (System.nanoTime) an address over its limit is refused without a lookup. */
    private final Cache<String, Long> blockedUntil;

    @Inject
    public UnauthorizedLimiter(
            @ConfigProperty(name = "cetus.rate-limit.unauthorized.per-minute") double perMinute,
            @ConfigProperty(name = "cetus.rate-limit.unauthorized.burst") int burst,
            @ConfigProperty(name = "cetus.cache.access.max-entries", defaultValue = "4096") int capacity,
            RateLimiter buckets,
            Caches caches) {
        this.limits = new Limits(perMinute / 60, burst);
        this.buckets = buckets;
        // A block lasts until the next token, at most one refill interval.
        Duration longestBlock =
                Duration.ofMillis((long) Math.ceil(60_000 / perMinute)).plusSeconds(1);
        this.blockedUntil = caches.local("unauthorized-blocks", capacity, longestBlock);
    }

    /** How long {@code address} must still wait, if it went over its limit. */
    public Optional<Duration> blocked(String address) {
        return blockedUntil
                .find(bucketOf(address), Optional::empty)
                .map(until -> Duration.ofNanos(until - System.nanoTime()))
                .filter(wait -> wait.isPositive());
    }

    /** Counts a refused key from {@code address}; when that puts it over its limit, how long it must wait. */
    public Optional<Duration> refused(String address) {
        String bucket = bucketOf(address);
        Optional<Duration> wait = buckets.acquire("unauthorized:" + bucket, limits);
        wait.ifPresent(duration -> {
            long until = System.nanoTime() + duration.toNanos();
            blockedUntil.invalidate(bucket);
            blockedUntil.get(bucket, () -> until);
        });
        return wait;
    }

    /**
     * An IPv6 client usually holds a whole /64, so it shares one bucket; otherwise each of its addresses would get
     * its own limit. {@code address} is canonical (RequestOriginResolver): eight groups, without "::".
     */
    static String bucketOf(String address) {
        if (!address.contains(":")) {
            return address;
        }
        String[] groups = address.split(":", -1);
        return groups.length < 4 ? address : String.join(":", groups[0], groups[1], groups[2], groups[3]) + "::/64";
    }
}
