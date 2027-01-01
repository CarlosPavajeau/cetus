package com.cantte.cetus.api.pos;

import com.cantte.cetus.api.auth.ApiPrincipal;
import com.cantte.cetus.api.documents.DocumentFiles;
import com.cantte.cetus.api.documents.SynchronousCreation;
import com.cantte.cetus.domain.model.DocumentType;
import com.cantte.cetus.domain.model.Environment;
import com.cantte.cetus.persistence.entity.DocumentEntity;
import io.smallrye.common.annotation.Blocking;
import io.smallrye.mutiny.Uni;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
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

@Path("/v1/pos-adjustment-notes")
@Produces(MediaType.APPLICATION_JSON)
@Tag(name = "Notas de ajuste POS")
@SecurityRequirement(name = "apiKey")
@APIResponse(responseCode = "401", ref = "Unauthorized")
@APIResponse(responseCode = "403", ref = "Forbidden")
@APIResponse(responseCode = "429", ref = "TooManyRequests")
@APIResponse(responseCode = "500", ref = "InternalError")
public class PosAdjustmentNoteResource {

    @Inject
    ApiPrincipal principal;

    @Inject
    PosAdjustmentNoteService service;

    @Inject
    SynchronousCreation creation;

    @Inject
    DocumentFiles files;

    @POST
    @Blocking
    @Operation(
            summary = "Crear una nota de ajuste POS",
            description = "Anula un tiquete aceptado o disminuye su valor, por ejemplo por una devolución. La "
                    + "suma de sus notas no puede superar el total del tiquete. Responde 202 con estado `RECEIVED`; "
                    + "Cetus firma la nota, la envía a la DIAN y, si el comprador tiene correo, se la entrega. Con `wait`, "
                    + "responde 200 con el resultado si llega a tiempo. Si no, consúltalo con "
                    + "`GET /v1/pos-adjustment-notes/{id}` o con el webhook `pos_adjustment_note.accepted`. Fuera del "
                    + "sandbox, el emisor necesita un rango de notas de ajuste, que no lleva resolución.")
    @APIResponse(
            responseCode = "200",
            description =
                    "La nota con su resultado: la respuesta con `wait`, si llega a tiempo. Mira `status`, que puede ser "
                            + "`ACCEPTED`, `REJECTED` o `FAILED`.",
            headers = {
                @Header(name = "X-Request-Id", ref = "X-Request-Id"),
                @Header(name = "Idempotent-Replayed", ref = "Idempotent-Replayed")
            },
            content =
                    @Content(
                            mediaType = MediaType.APPLICATION_JSON,
                            schema = @Schema(implementation = PosAdjustmentNoteResponse.class)))
    @APIResponse(
            responseCode = "202",
            description = "Nota recibida y encolada. Repetir la petición con la misma `Idempotency-Key` "
                    + "devuelve esta misma respuesta.",
            headers = {
                @Header(name = "X-Request-Id", ref = "X-Request-Id"),
                @Header(name = "Idempotent-Replayed", ref = "Idempotent-Replayed")
            },
            content =
                    @Content(
                            mediaType = MediaType.APPLICATION_JSON,
                            schema = @Schema(implementation = PosAdjustmentNoteResponse.class),
                            examples = @ExampleObject(name = "recibida", ref = "PosAdjustmentNoteReceived")))
    @APIResponse(responseCode = "400", ref = "BadRequest")
    @APIResponse(responseCode = "402", ref = "CreditsRefused")
    @APIResponse(responseCode = "404", ref = "NotFound")
    @APIResponse(responseCode = "409", ref = "IdempotencyConflict")
    @APIResponse(responseCode = "422", ref = "PosAdjustmentNoteRejected")
    @APIResponse(responseCode = "429", ref = "TooManyDocuments")
    public Uni<Response> create(
            @Parameter(ref = "IdempotencyKey") @HeaderParam("Idempotency-Key") @NotBlank @Size(max = 100)
                    String idempotencyKey,
            @Parameter(ref = "WaitSeconds") @QueryParam("wait") @Pattern(regexp = SynchronousCreation.SECONDS)
                    String wait,
            @RequestBody(
                            content =
                                    @Content(
                                            mediaType = MediaType.APPLICATION_JSON,
                                            examples = {
                                                @ExampleObject(
                                                        name = "anulacion",
                                                        ref = "CancellationPosAdjustmentNote"),
                                                @ExampleObject(
                                                        name = "devolucion",
                                                        ref = "PartialReturnPosAdjustmentNote")
                                            }))
                    @Valid
                    @NotNull
                    PosAdjustmentNoteRequest request) {
        UUID accountId = principal.accountId();
        Environment environment = principal.environment();
        return creation.accept(
                wait,
                accountId,
                environment,
                DocumentType.POS_ADJUSTMENT_NOTE,
                idempotencyKey,
                request,
                rawJson -> PosAdjustmentNoteResponse.from(service.create(accountId, environment, request, rawJson)),
                PosAdjustmentNoteResponse::from);
    }

    @GET
    @Path("/{id}")
    @Transactional
    @Operation(
            summary = "Consultar una nota de ajuste POS",
            description = "La nota con su estado ante la DIAN, el tiquete que corrige y sus entregas al comprador.")
    @APIResponse(responseCode = "200", description = "La nota.")
    @APIResponse(responseCode = "404", ref = "NotFound")
    public PosAdjustmentNoteResponse get(@Parameter(ref = "DocumentId") @PathParam("id") UUID id) {
        return DocumentEntity.findForAccount(principal.accountId(), id, principal.environment())
                .filter(doc -> doc.documentType == DocumentType.POS_ADJUSTMENT_NOTE)
                .map(PosAdjustmentNoteResponse::from)
                .orElseThrow(() -> new NotFoundException("POS adjustment note not found"));
    }

    @GET
    @Path("/{id}/files/{file}")
    @Transactional
    @Operation(
            summary = "Descargar un archivo de la nota de ajuste POS",
            description = "Una URL temporal para descargar el XML firmado, el PDF o el AttachedDocument de la nota.")
    @APIResponse(responseCode = "200", description = "La URL de descarga.")
    @APIResponse(responseCode = "404", ref = "FileNotFound")
    public DocumentFiles.DocumentFileResponse file(
            @Parameter(ref = "DocumentId") @PathParam("id") UUID id,
            @Parameter(ref = "DocumentFile") @PathParam("file") String file) {
        return files.presign(
                principal.accountId(), principal.environment(), id, DocumentType.POS_ADJUSTMENT_NOTE, file);
    }
}
