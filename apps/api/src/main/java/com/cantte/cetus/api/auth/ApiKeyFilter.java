package com.cantte.cetus.api.auth;

import com.cantte.cetus.api.audit.RequestOriginResolver;
import com.cantte.cetus.api.error.ProblemDetail;
import com.cantte.cetus.domain.model.Environment;
import com.cantte.cetus.persistence.entity.AccountEntity;
import io.micrometer.core.instrument.MeterRegistry;
import io.opentelemetry.api.trace.Span;
import jakarta.annotation.Priority;
import jakarta.inject.Inject;
import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.Provider;
import java.time.Duration;
import java.util.Optional;

/**
 * Authenticates /v1/** with "Authorization: Bearer cetus_{env}_..." and applies the per-key rate limit
 * (429 rate_limited with Retry-After). While EdgeGuard knows the client's address, an address with too many refused
 * keys gets that same 429 before its key is looked up (UnauthorizedLimiter).
 */
@Provider
@Priority(Priorities.AUTHENTICATION)
public class ApiKeyFilter implements ContainerRequestFilter {

    @Inject
    ApiPrincipal principal;

    @Inject
    AccessCache access;

    @Inject
    ApiKeyRateLimiter rateLimiter;

    @Inject
    UnauthorizedLimiter unauthorizedLimiter;

    @Inject
    EdgeGuard edge;

    @Inject
    RequestOriginResolver origin;

    @Inject
    MeterRegistry meters;

    @Override
    public void filter(ContainerRequestContext request) {
        if (!request.getUriInfo().getPath().startsWith("/v1/")) {
            return;
        }
        String address = edge.enforced() ? origin.resolve().ipAddress() : null;
        if (address != null) {
            Optional<Duration> blocked = unauthorizedLimiter.blocked(address);
            if (blocked.isPresent()) {
                authenticated(null, "address_limited");
                tooManyRequests(request, blocked.get(), "Too many invalid API keys from this address");
                return;
            }
        }
        String header = request.getHeaderString(HttpHeaders.AUTHORIZATION);
        if (header == null || !header.startsWith("Bearer cetus_")) {
            refuse(request, address, "Missing or malformed API key");
            return;
        }
        String secret = header.substring("Bearer ".length()).trim();
        Optional<AccessCache.ApiKeyAccess> found =
                ApiKeys.wellFormed(secret) ? access.apiKey(ApiKeys.hash(secret)) : Optional.empty();
        Optional<AccessCache.AccountAccess> accountFound = found.flatMap(key -> access.account(key.accountId()));
        if (accountFound.isEmpty()) {
            refuse(request, address, "Invalid or revoked API key");
            return;
        }
        AccessCache.ApiKeyAccess key = found.orElseThrow();
        access.used(key);
        AccessCache.AccountAccess account = accountFound.get();
        Span.current()
                .setAttribute("cetus.account.id", key.accountId().toString())
                .setAttribute("cetus.api_key.id", key.id().toString())
                .setAttribute("environment", key.environment().name());
        if (account.status() != AccountEntity.Status.ACTIVE) {
            authenticated(key.environment(), "suspended");
            abort(request, Response.Status.FORBIDDEN, "account_suspended", "This account is suspended");
            return;
        }
        Optional<Duration> wait = rateLimiter.acquire(key.id(), key.accountId(), key.environment(), account.limits());
        if (wait.isPresent()) {
            authenticated(key.environment(), "rate_limited");
            tooManyRequests(request, wait.get(), "Too many requests for this API key");
            return;
        }
        authenticated(key.environment(), "ok");
        principal.set(key.accountId(), key.environment(), key.id());
    }

    /** 401; with a known {@code address}, also counted against it, and the one past its limit gets 429 instead. */
    private void refuse(ContainerRequestContext request, String address, String message) {
        Optional<Duration> wait = address == null ? Optional.empty() : unauthorizedLimiter.refused(address);
        if (wait.isPresent()) {
            authenticated(null, "address_limited");
            tooManyRequests(request, wait.get(), "Too many invalid API keys from this address");
            return;
        }
        authenticated(null, "unauthorized");
        abort(request, message);
    }

    private static void tooManyRequests(ContainerRequestContext request, Duration wait, String message) {
        long seconds = Math.max(1, (long) Math.ceil(wait.toMillis() / 1000.0));
        request.abortWith(ProblemDetail.builder(429, "rate_limited", message + "; retry in " + seconds + " s")
                .header("Retry-After", seconds)
                .build());
    }

    /** {@code environment} is "none" when no key was found. */
    private void authenticated(Environment environment, String outcome) {
        meters.counter(
                        "cetus.api_keys.authentications",
                        "environment",
                        environment == null ? "none" : environment.name(),
                        "outcome",
                        outcome)
                .increment();
    }

    private static void abort(ContainerRequestContext request, String message) {
        abort(request, Response.Status.UNAUTHORIZED, "unauthorized", message);
    }

    private static void abort(ContainerRequestContext request, Response.Status status, String code, String message) {
        request.abortWith(ProblemDetail.response(status.getStatusCode(), code, message));
    }
}
