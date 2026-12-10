package com.cantte.cetus.api.auth;

import io.micrometer.core.instrument.MeterRegistry;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.ext.web.Router;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

/**
 * With {@code cetus.edge.secret} set, a request through the public domain is served only if it passed through
 * Cloudflare: a Transform Rule of the API's domain adds {@code X-Cetus-Edge-Secret} with that value, and without it
 * the API answers 403 before reading the body or looking up a key. Railway's edge also answers for the domain when
 * reached directly, so the secret is what keeps a caller from skipping Cloudflare's rate limits and from sending the
 * {@code CF-Connecting-IP} it likes. Private hosts (PrivatePaths: the private network, the health check, localhost)
 * never pass through Cloudflare and need no secret.
 *
 * <p>A refusal is counted in {@code cetus.edge.rejections} and logged at most once a minute.
 *
 * <p>Unset, every request is let through and the client's address is the connection's, which behind Railway's proxy
 * is the proxy's: set the secret only once Cloudflare sends the header.
 */
@ApplicationScoped
public class EdgeGuard {

    static final String SECRET_HEADER = "X-Cetus-Edge-Secret";
    static final String CLIENT_IP_HEADER = "CF-Connecting-IP";
    static final int MIN_SECRET_LENGTH = 32;

    private static final Logger LOG = Logger.getLogger(EdgeGuard.class);
    private static final long LOG_EVERY_NANOS = Duration.ofMinutes(1).toNanos();
    private static final byte[] FORBIDDEN = """
            {"type":"about:blank","title":"Forbidden","status":403,\
            "detail":"The request did not come through the API's proxy","code":"forbidden"}\
            """.getBytes(StandardCharsets.UTF_8);

    /** Every value admitted: the current one and, while rotating, the next. */
    private final List<byte[]> secrets;

    private final PrivatePaths privatePaths;
    private final MeterRegistry meters;
    private final AtomicLong lastLog = new AtomicLong(System.nanoTime() - LOG_EVERY_NANOS);
    private final AtomicLong refusedSinceLog = new AtomicLong();

    /**
     * {@code cetus.edge.secret} takes several values separated by commas, so it can be rotated without a 403 in
     * between: add the new value, point Cloudflare at it, then drop the old one.
     */
    @Inject
    public EdgeGuard(
            @ConfigProperty(name = "cetus.edge.secret") Optional<List<String>> secrets,
            PrivatePaths privatePaths,
            MeterRegistry meters) {
        List<String> values = secrets.orElse(List.of()).stream()
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .toList();
        if (values.stream().anyMatch(value -> value.length() < MIN_SECRET_LENGTH)) {
            throw new IllegalStateException(
                    "Each value of cetus.edge.secret must be at least " + MIN_SECRET_LENGTH + " characters");
        }
        this.secrets = values.stream()
                .map(value -> value.getBytes(StandardCharsets.UTF_8))
                .toList();
        this.privatePaths = privatePaths;
        this.meters = meters;
    }

    /** Right after PrivatePaths, so a private path through the public domain is still a 404. */
    void register(@Observes Router router) {
        router.route().order(Integer.MIN_VALUE + 1).handler(ctx -> {
            Optional<String> refusal = refusal(ctx.request());
            if (refusal.isEmpty()) {
                ctx.next();
                return;
            }
            refused(refusal.get());
            ctx.response()
                    .setStatusCode(403)
                    .putHeader("Content-Type", "application/problem+json")
                    .end(Buffer.buffer(FORBIDDEN));
        });
    }

    /** Whether requests through the public domain must carry the secret, and so their client address is known. */
    public boolean enforced() {
        return !secrets.isEmpty();
    }

    /**
     * The client's address as Cloudflare saw it, as sent (not validated): only for a request through the public
     * domain while the secret is enforced, since only then did Cloudflare set it.
     */
    public Optional<String> clientIp(HttpServerRequest request) {
        if (!enforced() || privatePaths.isPrivateHost(request)) {
            return Optional.empty();
        }
        return Optional.ofNullable(request.getHeader(CLIENT_IP_HEADER));
    }

    /** Empty when the request may go on; otherwise why not: "missing" or "mismatch" (the outcome counted). */
    Optional<String> refusal(HttpServerRequest request) {
        if (!enforced() || privatePaths.isPrivateHost(request)) {
            return Optional.empty();
        }
        String given = request.getHeader(SECRET_HEADER);
        if (given == null) {
            return Optional.of("missing");
        }
        byte[] bytes = given.getBytes(StandardCharsets.UTF_8);
        boolean matches = false;
        // Every value is compared, each with MessageDigest.isEqual, so the time taken says nothing about them.
        for (byte[] secret : secrets) {
            matches |= MessageDigest.isEqual(bytes, secret);
        }
        return matches ? Optional.empty() : Optional.of("mismatch");
    }

    /**
     * Counted, and logged at most once a minute: when Cloudflare stops sending the secret, every public request is
     * refused, and the count is how that shows up instead of only as less traffic.
     */
    void refused(String outcome) {
        meters.counter("cetus.edge.rejections", "outcome", outcome).increment();
        long refused = refusedSinceLog.incrementAndGet();
        long now = System.nanoTime();
        long last = lastLog.get();
        if (now - last >= LOG_EVERY_NANOS && lastLog.compareAndSet(last, now)) {
            refusedSinceLog.addAndGet(-refused);
            LOG.warnf(
                    "Refused %d requests without the edge secret since the last notice (latest: %s); check Cloudflare's"
                            + " Transform Rule for the API",
                    refused, outcome);
        }
    }
}
