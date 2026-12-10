package com.cantte.cetus.api.leads;

import com.cantte.cetus.api.auth.ApiKeys;
import com.cantte.cetus.api.error.ProblemDetail;
import com.cantte.cetus.jobs.JobQueue;
import com.cantte.cetus.jobs.JobTypes;
import com.cantte.cetus.persistence.entity.LeadEntity;
import com.cantte.cetus.persistence.entity.LeadEntity.Integration;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.validation.constraints.Pattern;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import java.time.OffsetDateTime;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;

/**
 * The page behind an "Avísame" confirmation link. No session: the token proves the address receives email, so
 * these paths are open to the console server (they stay private, like all of /console/**). Opening the page does
 * not spend the link; confirming does, so a mail scanner that follows links cannot subscribe an address on its
 * own. Confirming queues the worker's job again, which now subscribes the address and tells the team.
 */
@Path("/console/public/lead-confirmations/{token}")
@Produces(MediaType.APPLICATION_JSON)
@APIResponse(
        responseCode = "404",
        description = "Not Found",
        content =
                @Content(mediaType = ProblemDetail.MEDIA_TYPE, schema = @Schema(implementation = ProblemDetail.class)))
public class LeadConfirmationResource {

    /** Same shape as the other one-time links (CertificateUploadResource.TOKEN): 32 random bytes in base64url. */
    static final String TOKEN = "[A-Za-z0-9_-]{43}";

    @Inject
    JobQueue jobs;

    @GET
    @Transactional
    @APIResponse(responseCode = "200", description = "OK")
    public LeadConfirmationView get(@PathParam("token") @Pattern(regexp = TOKEN) String token) {
        LeadEntity lead = LeadEntity.findPendingByToken(ApiKeys.hash(token), OffsetDateTime.now())
                .orElseThrow(LeadLinkNotFound::new);
        return view(lead);
    }

    /** The row is locked, so two clicks on the link confirm once and the other one finds it used. */
    @POST
    @Transactional
    @APIResponse(responseCode = "200", description = "OK")
    public LeadConfirmationView confirm(@PathParam("token") @Pattern(regexp = TOKEN) String token) {
        OffsetDateTime now = OffsetDateTime.now();
        LeadEntity lead =
                LeadEntity.findPendingByTokenForUpdate(ApiKeys.hash(token), now).orElseThrow(LeadLinkNotFound::new);
        lead.confirmedAt = now;
        lead.clearConfirmationToken();
        jobs.enqueue(JobTypes.SEND_LEAD, lead.id);
        return view(lead);
    }

    private static LeadConfirmationView view(LeadEntity lead) {
        return new LeadConfirmationView(Integration.valueOf(String.valueOf(lead.details.get("integration"))));
    }

    /** Unknown, expired or already used: the page says the same for all. */
    static class LeadLinkNotFound extends NotFoundException {
        LeadLinkNotFound() {
            super("This link is no longer valid");
        }
    }

    public record LeadConfirmationView(Integration integration) {}
}
