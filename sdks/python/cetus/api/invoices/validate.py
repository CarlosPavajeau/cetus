from http import HTTPStatus
from typing import Any

import httpx

from ... import errors
from ...client import AuthenticatedClient, Client
from ...models.document_validation import DocumentValidation
from ...models.invoice_request import InvoiceRequest
from ...models.problem_detail import ProblemDetail
from ...types import Response


def _get_kwargs(
    *,
    body: InvoiceRequest,
) -> dict[str, Any]:
    headers: dict[str, Any] = {}

    _kwargs: dict[str, Any] = {
        "method": "post",
        "url": "/v1/invoices/validate",
    }

    _kwargs["json"] = body.to_dict()

    headers["Content-Type"] = "application/json"

    _kwargs["headers"] = headers
    return _kwargs


def _parse_response(
    *, client: AuthenticatedClient | Client, response: httpx.Response
) -> DocumentValidation | ProblemDetail | None:
    if response.status_code == 200:
        response_200 = DocumentValidation.from_dict(response.json())

        return response_200

    if response.status_code == 400:
        response_400 = ProblemDetail.from_dict(response.json())

        return response_400

    if response.status_code == 401:
        response_401 = ProblemDetail.from_dict(response.json())

        return response_401

    if response.status_code == 403:
        response_403 = ProblemDetail.from_dict(response.json())

        return response_403

    if response.status_code == 429:
        response_429 = ProblemDetail.from_dict(response.json())

        return response_429

    if response.status_code == 500:
        response_500 = ProblemDetail.from_dict(response.json())

        return response_500

    if client.raise_on_unexpected_status:
        raise errors.UnexpectedStatus(response.status_code, response.content)
    else:
        return None


def _build_response(
    *, client: AuthenticatedClient | Client, response: httpx.Response
) -> Response[DocumentValidation | ProblemDetail]:
    return Response(
        status_code=HTTPStatus(response.status_code),
        content=response.content,
        headers=response.headers,
        parsed=_parse_response(client=client, response=response),
    )


def sync_detailed(
    *,
    client: AuthenticatedClient,
    body: InvoiceRequest,
) -> Response[DocumentValidation | ProblemDetail]:
    """Validar una factura sin emitirla

     Revisa la factura como lo haría `POST /v1/invoices`, pero sin asignarle número, sin consumir
    créditos y sin guardarla, y responde con todo lo que encuentra, no solo con lo primero. Cada
    hallazgo trae el código de error que respondería la emisión y, cuando evita un rechazo de la DIAN,
    la regla y la pista para corregirlo. Las reglas son las que Cetus revisa antes de enviar: la DIAN no
    ofrece un servicio para validar sin emitir, así que una factura válida aquí todavía puede tener
    rechazos que solo la DIAN detecta.

    Args:
        body (InvoiceRequest): Una factura electrónica de venta.

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[DocumentValidation | ProblemDetail]
    """

    kwargs = _get_kwargs(
        body=body,
    )

    response = client.get_httpx_client().request(
        **kwargs,
    )

    return _build_response(client=client, response=response)


def sync(
    *,
    client: AuthenticatedClient,
    body: InvoiceRequest,
) -> DocumentValidation | ProblemDetail | None:
    """Validar una factura sin emitirla

     Revisa la factura como lo haría `POST /v1/invoices`, pero sin asignarle número, sin consumir
    créditos y sin guardarla, y responde con todo lo que encuentra, no solo con lo primero. Cada
    hallazgo trae el código de error que respondería la emisión y, cuando evita un rechazo de la DIAN,
    la regla y la pista para corregirlo. Las reglas son las que Cetus revisa antes de enviar: la DIAN no
    ofrece un servicio para validar sin emitir, así que una factura válida aquí todavía puede tener
    rechazos que solo la DIAN detecta.

    Args:
        body (InvoiceRequest): Una factura electrónica de venta.

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        DocumentValidation | ProblemDetail
    """

    return sync_detailed(
        client=client,
        body=body,
    ).parsed


async def asyncio_detailed(
    *,
    client: AuthenticatedClient,
    body: InvoiceRequest,
) -> Response[DocumentValidation | ProblemDetail]:
    """Validar una factura sin emitirla

     Revisa la factura como lo haría `POST /v1/invoices`, pero sin asignarle número, sin consumir
    créditos y sin guardarla, y responde con todo lo que encuentra, no solo con lo primero. Cada
    hallazgo trae el código de error que respondería la emisión y, cuando evita un rechazo de la DIAN,
    la regla y la pista para corregirlo. Las reglas son las que Cetus revisa antes de enviar: la DIAN no
    ofrece un servicio para validar sin emitir, así que una factura válida aquí todavía puede tener
    rechazos que solo la DIAN detecta.

    Args:
        body (InvoiceRequest): Una factura electrónica de venta.

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[DocumentValidation | ProblemDetail]
    """

    kwargs = _get_kwargs(
        body=body,
    )

    response = await client.get_async_httpx_client().request(**kwargs)

    return _build_response(client=client, response=response)


async def asyncio(
    *,
    client: AuthenticatedClient,
    body: InvoiceRequest,
) -> DocumentValidation | ProblemDetail | None:
    """Validar una factura sin emitirla

     Revisa la factura como lo haría `POST /v1/invoices`, pero sin asignarle número, sin consumir
    créditos y sin guardarla, y responde con todo lo que encuentra, no solo con lo primero. Cada
    hallazgo trae el código de error que respondería la emisión y, cuando evita un rechazo de la DIAN,
    la regla y la pista para corregirlo. Las reglas son las que Cetus revisa antes de enviar: la DIAN no
    ofrece un servicio para validar sin emitir, así que una factura válida aquí todavía puede tener
    rechazos que solo la DIAN detecta.

    Args:
        body (InvoiceRequest): Una factura electrónica de venta.

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        DocumentValidation | ProblemDetail
    """

    return (
        await asyncio_detailed(
            client=client,
            body=body,
        )
    ).parsed
