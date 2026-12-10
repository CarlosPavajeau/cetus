package com.cantte.cetus.api.auth;

import com.cantte.cetus.api.error.ProblemDetail;
import jakarta.annotation.Priority;
import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.ext.Provider;
import java.util.Locale;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * A body sent through the public domain (/v1/**, /internal/**, /public/**) is refused above
 * {@code cetus.http.public-body-max-bytes} before it is read or its API key is looked up: a document of hundreds of
 * lines takes tens of KB. Batches keep their own, larger limit (BatchRequestLimits). The console's routes,
 * private (PrivatePaths), keep the server's limit, which their attachments need. A body without a declared length
 * still stops at the server's limit. It runs after ApiKeyUsageFilter, so its 413 carries X-Request-Id like any other
 * /v1 answer.
 */
@Provider
@Priority(Priorities.AUTHENTICATION - 5)
public class PublicBodyLimit implements ContainerRequestFilter {

    private static final String BATCHES = "/v1/invoice-batches";

    @ConfigProperty(name = "cetus.http.public-body-max-bytes")
    long maxBytes;

    @Override
    public void filter(ContainerRequestContext request) {
        if (request.getLength() <= maxBytes || isExempt(request.getUriInfo().getPath())) {
            return;
        }
        request.abortWith(ProblemDetail.response(
                413, "request_too_large", "The request body is larger than " + maxBytes + " bytes"));
    }

    static boolean isExempt(String path) {
        String normalized =
                path.replaceAll("/{2,}", "/").replaceFirst("/+$", "").toLowerCase(Locale.ROOT);
        return normalized.equals(BATCHES) || PrivatePaths.isPrivatePath(normalized + "/");
    }
}
