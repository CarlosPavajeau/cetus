package com.cantte.cetus.api.auth;

import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.ext.web.Router;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Optional;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * With {@code cetus.edge.secret} set, a request through the public domain is served only if it passed through
 * Cloudflare: a Transform Rule of the API's domain adds {@code X-Cetus-Edge-Secret} with that value, and without it
 * the API answers 403 before reading the body or looking up a key. Railway's edge also answers for the domain when
 * reached directly, so the secret is what keeps a caller from skipping Cloudflare's rate limits and from sending the
 * {@code CF-Connecting-IP} it likes. Private hosts (PrivatePaths: the private network, the health check, localhost)
 * never pass through Cloudflare and need no secret.
 *
 * <p>Unset, every request is let through and the client's address is the connection's, which behind Railway's proxy
 * is the proxy's: set the secret only once Cloudflare sends the header.
 */
@ApplicationScoped
public class EdgeGuard {

    static final String SECRET_HEADER = "X-Cetus-Edge-Secret";
    static final String CLIENT_IP_HEADER = "CF-Connecting-IP";
    static final int MIN_SECRET_LENGTH = 32;

    private static final byte[] FORBIDDEN = """
            {"type":"about:blank","title":"Forbidden","status":403,"detail":"Use the public domain","code":"forbidden"}\
            """.getBytes(StandardCharsets.UTF_8);

    private final Optional<byte[]> secret;
    private final PrivatePaths privatePaths;

    @Inject
    public EdgeGuard(@ConfigProperty(name = "cetus.edge.secret") Optional<String> secret, PrivatePaths privatePaths) {
        secret.filter(value -> value.length() < MIN_SECRET_LENGTH).ifPresent(_ -> {
            throw new IllegalStateException("cetus.edge.secret must be at least " + MIN_SECRET_LENGTH + " characters");
        });
        this.secret = secret.map(value -> value.getBytes(StandardCharsets.UTF_8));
        this.privatePaths = privatePaths;
    }

    /** Right after PrivatePaths, so a private path through the public domain is still a 404. */
    void register(@Observes Router router) {
        router.route().order(Integer.MIN_VALUE + 1).handler(ctx -> {
            if (admits(ctx.request())) {
                ctx.next();
                return;
            }
            ctx.response()
                    .setStatusCode(403)
                    .putHeader("Content-Type", "application/problem+json")
                    .end(Buffer.buffer(FORBIDDEN));
        });
    }

    /** Whether requests through the public domain must carry the secret, and so their client address is known. */
    public boolean enforced() {
        return secret.isPresent();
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

    boolean admits(HttpServerRequest request) {
        if (secret.isEmpty() || privatePaths.isPrivateHost(request)) {
            return true;
        }
        String given = request.getHeader(SECRET_HEADER);
        // MessageDigest.isEqual takes the same time wherever the values differ.
        return given != null && MessageDigest.isEqual(given.getBytes(StandardCharsets.UTF_8), secret.get());
    }
}
