package com.cantte.cetus.api.batches;

import com.cantte.cetus.api.auth.ApiPrincipal;
import com.cantte.cetus.api.documents.IdempotentCreation;
import com.cantte.cetus.api.invoices.InvoiceService;
import com.cantte.cetus.domain.model.DocumentStatus;
import com.cantte.cetus.persistence.entity.DocumentBatchEntity;
import com.cantte.cetus.persistence.entity.IssuerEntity;
import com.fasterxml.jackson.core.JsonProcessingException;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.headers.Header;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.ExampleObject;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.parameters.Parameter;
import org.eclipse.microprofile.openapi.annotations.parameters.RequestBody;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.security.SecurityRequirement;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

/** Invoices issued together through the API, on the same engine as the console's batches. */
@Path("/v1/invoice-batches")
@Produces(MediaType.APPLICATION_JSON)
@Tag(name = "Lotes de facturas")
@SecurityRequirement(name = "apiKey")
@APIResponse(responseCode = "401", ref = "Unauthorized")
@APIResponse(responseCode = "403", ref = "Forbidden")
@APIResponse(responseCode = "429", ref = "TooManyRequests")
@APIResponse(responseCode = "500", ref = "InternalError")
public class InvoiceBatchResource {

    @Inject
    ApiPrincipal principal;

    @Inject
    IdempotentCreation idempotentCreation;

    @Inject
    BatchIntake intake;

    @POST
    @Transactional
    @Operation(
            summary = "Crear un lote de facturas",
            description = "Recibe hasta 1000 facturas de un mismo emisor y responde 202 antes de numerarlas. "
                    + "Valida todas al recibirlas: si alguna tiene errores, responde 422 con todos ellos y no "
                    + "guarda ninguna. Después, Cetus numera las facturas en el orden del lote y las envía a la "
                    + "DIAN en segundo plano. Sigue el avance con `GET /v1/invoice-batches/{id}` o con el webhook "
                    + "`batch.completed`.")
    @APIResponse(
            responseCode = "202",
            description = "Lote recibido. Repetir la petición con la misma `Idempotency-Key` devuelve esta "
                    + "misma respuesta.",
            headers = {
                @Header(name = "X-Request-Id", ref = "X-Request-Id"),
                @Header(name = "Idempotent-Replayed", ref = "Idempotent-Replayed")
            },
            content =
                    @Content(
                            mediaType = MediaType.APPLICATION_JSON,
                            schema = @Schema(implementation = InvoiceBatchViews.Created.class),
                            examples = @ExampleObject(name = "recibido", ref = "BatchReceived")))
    @APIResponse(responseCode = "400", ref = "BadRequest")
    @APIResponse(responseCode = "402", ref = "CreditsRefused")
    @APIResponse(responseCode = "409", ref = "BatchConflict")
    @APIResponse(responseCode = "411", ref = "BatchLengthRequired")
    @APIResponse(responseCode = "413", ref = "BatchTooLarge")
    @APIResponse(responseCode = "422", ref = "BatchRejected")
    @APIResponse(responseCode = "429", ref = "TooManyBatches")
    public Response create(
            @Parameter(ref = "IdempotencyKey") @HeaderParam("Idempotency-Key") @NotBlank @Size(max = 100)
                    String idempotencyKey,
            @RequestBody(
                            content =
                                    @Content(
                                            mediaType = MediaType.APPLICATION_JSON,
                                            examples = @ExampleObject(name = "catalogo", ref = "CatalogBatch")))
                    @Valid
                    @NotNull
                    InvoiceBatchViews.Request request)
            throws JsonProcessingException {
        UUID accountId = principal.accountId();
        BatchIntake.Origin from = new BatchIntake.Origin(DocumentBatchEntity.Source.API, null, null);
        return idempotentCreation.accept(
                accountId, principal.environment(), "invoice-batch:" + idempotencyKey, request, rawJson -> {
                    IssuerEntity issuer =
                            InvoiceService.resolveIssuer(accountId, principal.environment(), request.issuerId());
                    DocumentBatchEntity batch = intake.receive(accountId, issuer, request.toBatch(issuer.id), from);
                    return new InvoiceBatchViews.Created(batch.id, BatchViews.Status.of(batch.status), batch.items);
                });
    }

    @GET
    @Path("/{id}")
    @Transactional
    @Operation(
            summary = "Consultar un lote de facturas",
            description = "El estado del lote y cuántas de sus facturas aceptó, rechazó o tiene pendientes la DIAN.")
    @APIResponse(
            responseCode = "200",
            description = "El lote.",
            content =
                    @Content(
                            mediaType = MediaType.APPLICATION_JSON,
                            schema = @Schema(implementation = InvoiceBatchViews.Batch.class),
                            examples = @ExampleObject(name = "terminado", ref = "BatchCompleted")))
    @APIResponse(responseCode = "404", ref = "NotFound")
    public InvoiceBatchViews.Batch get(@Parameter(ref = "BatchId") @PathParam("id") UUID id) {
        DocumentBatchEntity batch = find(id);
        return InvoiceBatchViews.Batch.from(batch, batch.counts());
    }

    @GET
    @Path("/{id}/documents")
    @Transactional
    @Operation(
            summary = "Listar las facturas de un lote",
            description = "Las facturas que el lote ya creó, en el orden del lote, con su número y su estado ante "
                    + "la DIAN. Pasa `nextCursor` como `after` para pedir la siguiente página.")
    @APIResponse(responseCode = "200", description = "Una página de facturas.")
    @APIResponse(responseCode = "404", ref = "NotFound")
    public InvoiceBatchViews.DocumentPage documents(
            @Parameter(ref = "BatchId") @PathParam("id") UUID id,
            @Parameter(description = "Solo las facturas en este estado.") @QueryParam("status") DocumentStatus status,
            @Parameter(description = "Posición desde la que sigue la página: el `nextCursor` de la anterior.")
                    @QueryParam("after")
                    Integer after,
            @Parameter(description = "Facturas por página, de 1 a 100.") @QueryParam("limit") @DefaultValue("50")
                    int limit) {
        DocumentBatchEntity batch = find(id);
        BatchDocuments.Page page = BatchDocuments.page(batch.id, status, after, limit);
        return new InvoiceBatchViews.DocumentPage(
                page.documents().stream().map(InvoiceBatchViews.Document::from).toList(), page.nextAfter());
    }

    private DocumentBatchEntity find(UUID id) {
        return DocumentBatchEntity.findForAccount(principal.accountId(), id)
                .filter(batch -> batch.environment == principal.environment())
                .orElseThrow(() -> new NotFoundException("Batch not found"));
    }
}
