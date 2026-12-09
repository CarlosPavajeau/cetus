package com.cantte.cetus.api.console;

import com.cantte.cetus.api.audit.RequestOriginResolver;
import com.cantte.cetus.api.error.ProblemDetail;
import com.cantte.cetus.persistence.entity.DianRangeLookupEntity;
import com.cantte.cetus.persistence.entity.IssuerEntity;
import com.cantte.cetus.persistence.entity.NumberingRangeEntity;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import java.util.List;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;

@Path("/console/issuers")
@Produces(MediaType.APPLICATION_JSON)
@APIResponse(
        responseCode = "400",
        description = "Bad Request",
        content =
                @Content(mediaType = ProblemDetail.MEDIA_TYPE, schema = @Schema(implementation = ProblemDetail.class)))
@APIResponse(
        responseCode = "404",
        description = "Not Found",
        content =
                @Content(mediaType = ProblemDetail.MEDIA_TYPE, schema = @Schema(implementation = ProblemDetail.class)))
@APIResponse(
        responseCode = "422",
        description = "Unprocessable Entity",
        content =
                @Content(mediaType = ProblemDetail.MEDIA_TYPE, schema = @Schema(implementation = ProblemDetail.class)))
public class IssuerResource {

    @Inject
    ConsoleContext context;

    @Inject
    IssuerOnboardingService onboarding;

    @Inject
    RequestOriginResolver origin;

    @GET
    @Transactional
    @APIResponse(responseCode = "200", description = "OK")
    public List<IssuerViews.IssuerView> list() {
        return IssuerEntity.listByAccount(context.accountId()).stream()
                .map(IssuerViews.IssuerView::from)
                .toList();
    }

    @POST
    @Transactional
    @APIResponse(responseCode = "200", description = "OK")
    public IssuerViews.IssuerView create(@Valid @NotNull IssuerViews.CreateIssuerRequest request) {
        return IssuerViews.IssuerView.from(
                onboarding.create(context.accountId(), request, context.actor(), origin.resolve()));
    }

    @GET
    @Path("/{id}")
    @Transactional
    @APIResponse(responseCode = "200", description = "OK")
    public IssuerViews.IssuerDetailView get(@PathParam("id") UUID id) {
        return IssuerViews.IssuerDetailView.from(issuer(id));
    }

    @PUT
    @Path("/{id}")
    @Transactional
    @APIResponse(responseCode = "200", description = "OK")
    public IssuerViews.IssuerDetailView update(
            @PathParam("id") UUID id, @Valid @NotNull IssuerViews.UpdateIssuerRequest request) {
        return IssuerViews.IssuerDetailView.from(
                onboarding.update(issuer(id), request, context.actor(), origin.resolve()));
    }

    @PUT
    @Path("/{id}/software")
    @Transactional
    @APIResponse(responseCode = "200", description = "OK")
    public IssuerViews.IssuerView setSoftware(
            @PathParam("id") UUID id, @Valid @NotNull IssuerViews.SoftwareRequest request) {
        IssuerEntity issuer = issuer(id);
        onboarding.setSoftware(issuer, request, context.actor(), origin.resolve());
        return IssuerViews.IssuerView.from(issuer);
    }

    @PUT
    @Path("/{id}/certificate")
    @Transactional
    @APIResponse(responseCode = "200", description = "OK")
    public IssuerViews.IssuerView setCertificate(
            @PathParam("id") UUID id, @Valid @NotNull IssuerViews.CertificateRequest request) {
        IssuerEntity issuer = issuer(id);
        onboarding.setCertificate(issuer, request, context.actor(), origin.resolve());
        return IssuerViews.IssuerView.from(issuer);
    }

    /** Creates the production issuer of a test issuer in habilitación, and returns it. */
    @POST
    @Path("/{id}/promote")
    @Transactional
    @APIResponse(responseCode = "200", description = "OK")
    public IssuerViews.IssuerView promote(@PathParam("id") UUID id) {
        return IssuerViews.IssuerView.from(onboarding.promote(issuer(id), context.actor(), origin.resolve()));
    }

    @GET
    @Path("/{id}/numbering-ranges")
    @Transactional
    @APIResponse(responseCode = "200", description = "OK")
    public List<IssuerViews.NumberingRangeView> ranges(@PathParam("id") UUID id) {
        return NumberingRangeEntity.listByIssuer(issuer(id).id).stream()
                .map(IssuerViews.NumberingRangeView::from)
                .toList();
    }

    @POST
    @Path("/{id}/numbering-ranges")
    @Transactional
    @APIResponse(responseCode = "200", description = "OK")
    public IssuerViews.NumberingRangeView addRange(
            @PathParam("id") UUID id, @Valid @NotNull IssuerViews.NumberingRangeRequest request) {
        return IssuerViews.NumberingRangeView.from(
                onboarding.addRange(issuer(id), request, context.actor(), origin.resolve()));
    }

    /** Asks the worker to compare an invoice range with the DIAN again. */
    @POST
    @Path("/{id}/numbering-ranges/{rangeId}/verification")
    @Transactional
    @APIResponse(responseCode = "200", description = "OK")
    public IssuerViews.NumberingRangeView verifyRange(@PathParam("id") UUID id, @PathParam("rangeId") UUID rangeId) {
        return IssuerViews.NumberingRangeView.from(onboarding.verifyRange(issuer(id), rangeId));
    }

    /** Discards the range's technical key and asks the worker to bring the DIAN's. */
    @POST
    @Path("/{id}/numbering-ranges/{rangeId}/technical-key-from-dian")
    @Transactional
    @APIResponse(responseCode = "200", description = "OK")
    public IssuerViews.NumberingRangeView useDianTechnicalKey(
            @PathParam("id") UUID id, @PathParam("rangeId") UUID rangeId) {
        return IssuerViews.NumberingRangeView.from(
                onboarding.useDianTechnicalKey(issuer(id), rangeId, context.actor(), origin.resolve()));
    }

    /** The invoice ranges the DIAN authorized for the issuer's software, as last asked. */
    @GET
    @Path("/{id}/dian-ranges")
    @Transactional
    @APIResponse(responseCode = "200", description = "OK")
    public IssuerViews.DianRangeLookupView dianRanges(@PathParam("id") UUID id) {
        IssuerEntity issuer = issuer(id);
        return IssuerViews.DianRangeLookupView.from(issuer, DianRangeLookupEntity.findByIssuer(issuer.id));
    }

    /** Asks the worker which invoice ranges the DIAN authorized for a production issuer's software. */
    @POST
    @Path("/{id}/dian-ranges")
    @Transactional
    @APIResponse(responseCode = "200", description = "OK")
    public IssuerViews.DianRangeLookupView lookupDianRanges(@PathParam("id") UUID id) {
        IssuerEntity issuer = issuer(id);
        return IssuerViews.DianRangeLookupView.from(issuer, onboarding.lookupDianRanges(issuer));
    }

    private IssuerEntity issuer(UUID id) {
        return IssuerEntity.findForAccount(context.accountId(), id)
                .orElseThrow(() -> new NotFoundException("Issuer not found"));
    }
}
