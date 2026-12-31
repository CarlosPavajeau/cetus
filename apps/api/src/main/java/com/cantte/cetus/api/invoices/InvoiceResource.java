package com.cantte.cetus.api.invoices;

import com.cantte.cetus.api.auth.ApiPrincipal;
import com.cantte.cetus.api.documents.DocumentFiles;
import com.cantte.cetus.api.documents.IdempotentCreation;
import com.cantte.cetus.domain.model.DocumentType;
import com.cantte.cetus.persistence.entity.DocumentEntity;
import com.fasterxml.jackson.core.JsonProcessingException;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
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

@Path("/v1/invoices")
@Produces(MediaType.APPLICATION_JSON)
@Tag(name = "Facturas")
@SecurityRequirement(name = "apiKey")
@APIResponse(responseCode = "401", ref = "Unauthorized")
@APIResponse(responseCode = "403", ref = "Forbidden")
@APIResponse(responseCode = "429", ref = "TooManyRequests")
@APIResponse(responseCode = "500", ref = "InternalError")
public class InvoiceResource {

    @Inject
    ApiPrincipal principal;

    @Inject
    InvoiceService service;

    @Inject
    InvoicePrevalidation prevalidation;

    @Inject
    IdempotentCreation idempotentCreation;

    @Inject
    DocumentFiles files;

    @POST
    @Transactional
    @Operation(
            summary = "Crear una factura",
            description = "Valida la factura, le asigna el siguiente número del rango activo del emisor y la "
                    + "encola. Responde 202 con estado `RECEIVED`; Cetus la firma, la envía a la DIAN y la "
                    + "entrega al cliente en segundo plano. Consulta el resultado con `GET /v1/invoices/{id}` "
                    + "o con el webhook `invoice.accepted`.")
    @APIResponse(
            responseCode = "202",
            description = "Factura recibida y encolada. Repetir la petición con la misma `Idempotency-Key` "
                    + "devuelve esta misma respuesta.",
            headers = {
                @Header(name = "X-Request-Id", ref = "X-Request-Id"),
                @Header(name = "Idempotent-Replayed", ref = "Idempotent-Replayed")
            },
            content =
                    @Content(
                            mediaType = MediaType.APPLICATION_JSON,
                            schema = @Schema(implementation = InvoiceResponse.class),
                            examples = @ExampleObject(name = "recibida", ref = "InvoiceReceived")))
    @APIResponse(responseCode = "400", ref = "BadRequest")
    @APIResponse(responseCode = "402", ref = "CreditsRefused")
    @APIResponse(responseCode = "409", ref = "IdempotencyConflict")
    @APIResponse(responseCode = "422", ref = "InvoiceRejected")
    @APIResponse(responseCode = "429", ref = "TooManyDocuments")
    public Response create(
            @Parameter(ref = "IdempotencyKey") @HeaderParam("Idempotency-Key") @NotBlank @Size(max = 100)
                    String idempotencyKey,
            @RequestBody(
                            content =
                                    @Content(
                                            mediaType = MediaType.APPLICATION_JSON,
                                            examples = {
                                                @ExampleObject(name = "minima", ref = "MinimalInvoice"),
                                                @ExampleObject(name = "empresa", ref = "CompanyCreditInvoice")
                                            }))
                    @Valid
                    @NotNull
                    InvoiceRequest request)
            throws JsonProcessingException {
        return idempotentCreation.accept(
                principal.accountId(),
                principal.environment(),
                idempotencyKey,
                request,
                rawJson -> InvoiceResponse.created(
                        service.create(principal.accountId(), principal.environment(), request, rawJson)));
    }

    @POST
    @Path("/validate")
    @Transactional
    @Operation(
            summary = "Validar una factura sin emitirla",
            description = "Revisa la factura como lo haría `POST /v1/invoices`, pero sin asignarle número, sin "
                    + "consumir créditos y sin guardarla, y responde con todo lo que encuentra, no solo con lo "
                    + "primero. Cada hallazgo trae el código de error que respondería la emisión y, cuando evita "
                    + "un rechazo de la DIAN, la regla y la pista para corregirlo. Las reglas son las que Cetus "
                    + "revisa antes de enviar: la DIAN no ofrece un servicio para validar sin emitir, así que una "
                    + "factura válida aquí todavía puede tener rechazos que solo la DIAN detecta.")
    @APIResponse(
            responseCode = "200",
            description = "El resultado de la revisión. `valid` es falso si algún hallazgo es `ERROR`.",
            content =
                    @Content(
                            mediaType = MediaType.APPLICATION_JSON,
                            schema = @Schema(implementation = DocumentValidation.class)))
    @APIResponse(responseCode = "400", ref = "BadRequest")
    public DocumentValidation validate(
            @RequestBody(
                            content =
                                    @Content(
                                            mediaType = MediaType.APPLICATION_JSON,
                                            examples = {
                                                @ExampleObject(name = "minima", ref = "MinimalInvoice"),
                                                @ExampleObject(name = "empresa", ref = "CompanyCreditInvoice")
                                            }))
                    @Valid
                    @NotNull
                    InvoiceRequest request) {
        return prevalidation.validate(principal.accountId(), principal.environment(), request);
    }

    @GET
    @Path("/{id}")
    @Transactional
    @Operation(
            summary = "Consultar una factura",
            description = "La factura con su estado ante la DIAN, las notas crédito y débito emitidas sobre "
                    + "ella, el saldo que les queda y sus entregas al cliente.")
    @APIResponse(
            responseCode = "200",
            description = "La factura.",
            content =
                    @Content(
                            mediaType = MediaType.APPLICATION_JSON,
                            schema = @Schema(implementation = InvoiceResponse.class),
                            examples = {
                                @ExampleObject(name = "aceptada", ref = "InvoiceAccepted"),
                                @ExampleObject(name = "rechazada", ref = "InvoiceRejected")
                            }))
    @APIResponse(responseCode = "404", ref = "NotFound")
    public InvoiceResponse get(@Parameter(ref = "DocumentId") @PathParam("id") UUID id) {
        return DocumentEntity.findForAccount(principal.accountId(), id, principal.environment())
                .filter(doc -> doc.documentType == DocumentType.INVOICE)
                .map(InvoiceResponse::from)
                .orElseThrow(() -> new NotFoundException("Invoice not found"));
    }

    @GET
    @Path("/{id}/files/{file}")
    @Transactional
    @Operation(
            summary = "Descargar un archivo de la factura",
            description =
                    "Una URL temporal para descargar el XML firmado, el PDF o el AttachedDocument de " + "la factura.")
    @APIResponse(responseCode = "200", description = "La URL de descarga.")
    @APIResponse(responseCode = "404", ref = "FileNotFound")
    public DocumentFiles.DocumentFileResponse file(
            @Parameter(ref = "DocumentId") @PathParam("id") UUID id,
            @Parameter(ref = "DocumentFile") @PathParam("file") String file) {
        return files.presign(principal.accountId(), principal.environment(), id, DocumentType.INVOICE, file);
    }
}
