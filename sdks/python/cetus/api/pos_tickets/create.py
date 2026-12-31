from http import HTTPStatus
from typing import Any

import httpx

from ... import errors
from ...client import AuthenticatedClient, Client
from ...models.pos_ticket_request import PosTicketRequest
from ...models.pos_ticket_response import PosTicketResponse
from ...models.problem_detail import ProblemDetail
from ...types import Response


def _get_kwargs(
    *,
    body: PosTicketRequest,
    idempotency_key: str,
) -> dict[str, Any]:
    headers: dict[str, Any] = {}
    headers["Idempotency-Key"] = idempotency_key

    _kwargs: dict[str, Any] = {
        "method": "post",
        "url": "/v1/pos-tickets",
    }

    _kwargs["json"] = body.to_dict()

    headers["Content-Type"] = "application/json"

    _kwargs["headers"] = headers
    return _kwargs


def _parse_response(
    *, client: AuthenticatedClient | Client, response: httpx.Response
) -> PosTicketResponse | ProblemDetail | None:
    if response.status_code == 202:
        response_202 = PosTicketResponse.from_dict(response.json())

        return response_202

    if response.status_code == 400:
        response_400 = ProblemDetail.from_dict(response.json())

        return response_400

    if response.status_code == 401:
        response_401 = ProblemDetail.from_dict(response.json())

        return response_401

    if response.status_code == 402:
        response_402 = ProblemDetail.from_dict(response.json())

        return response_402

    if response.status_code == 403:
        response_403 = ProblemDetail.from_dict(response.json())

        return response_403

    if response.status_code == 409:
        response_409 = ProblemDetail.from_dict(response.json())

        return response_409

    if response.status_code == 422:
        response_422 = ProblemDetail.from_dict(response.json())

        return response_422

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
) -> Response[PosTicketResponse | ProblemDetail]:
    return Response(
        status_code=HTTPStatus(response.status_code),
        content=response.content,
        headers=response.headers,
        parsed=_parse_response(client=client, response=response),
    )


def sync_detailed(
    *,
    client: AuthenticatedClient,
    body: PosTicketRequest,
    idempotency_key: str,
) -> Response[PosTicketResponse | ProblemDetail]:
    """Crear un tiquete POS

     Valida la venta, le asigna el siguiente número del rango de tiquetes del emisor y la encola.
    Responde 202 con estado `RECEIVED`; Cetus firma el documento equivalente, lo envía a la DIAN y, si
    el comprador tiene correo, se lo entrega. Consulta el resultado con `GET /v1/pos-tickets/{id}` o con
    el webhook `pos_ticket.accepted`. Fuera del sandbox, el emisor necesita el software registrado ante
    la DIAN para el documento POS.

    Args:
        idempotency_key (str):
        body (PosTicketRequest): Un tiquete POS: el documento equivalente electrónico de una venta
            en caja.

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[PosTicketResponse | ProblemDetail]
    """

    kwargs = _get_kwargs(
        body=body,
        idempotency_key=idempotency_key,
    )

    response = client.get_httpx_client().request(
        **kwargs,
    )

    return _build_response(client=client, response=response)


def sync(
    *,
    client: AuthenticatedClient,
    body: PosTicketRequest,
    idempotency_key: str,
) -> PosTicketResponse | ProblemDetail | None:
    """Crear un tiquete POS

     Valida la venta, le asigna el siguiente número del rango de tiquetes del emisor y la encola.
    Responde 202 con estado `RECEIVED`; Cetus firma el documento equivalente, lo envía a la DIAN y, si
    el comprador tiene correo, se lo entrega. Consulta el resultado con `GET /v1/pos-tickets/{id}` o con
    el webhook `pos_ticket.accepted`. Fuera del sandbox, el emisor necesita el software registrado ante
    la DIAN para el documento POS.

    Args:
        idempotency_key (str):
        body (PosTicketRequest): Un tiquete POS: el documento equivalente electrónico de una venta
            en caja.

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        PosTicketResponse | ProblemDetail
    """

    return sync_detailed(
        client=client,
        body=body,
        idempotency_key=idempotency_key,
    ).parsed


async def asyncio_detailed(
    *,
    client: AuthenticatedClient,
    body: PosTicketRequest,
    idempotency_key: str,
) -> Response[PosTicketResponse | ProblemDetail]:
    """Crear un tiquete POS

     Valida la venta, le asigna el siguiente número del rango de tiquetes del emisor y la encola.
    Responde 202 con estado `RECEIVED`; Cetus firma el documento equivalente, lo envía a la DIAN y, si
    el comprador tiene correo, se lo entrega. Consulta el resultado con `GET /v1/pos-tickets/{id}` o con
    el webhook `pos_ticket.accepted`. Fuera del sandbox, el emisor necesita el software registrado ante
    la DIAN para el documento POS.

    Args:
        idempotency_key (str):
        body (PosTicketRequest): Un tiquete POS: el documento equivalente electrónico de una venta
            en caja.

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[PosTicketResponse | ProblemDetail]
    """

    kwargs = _get_kwargs(
        body=body,
        idempotency_key=idempotency_key,
    )

    response = await client.get_async_httpx_client().request(**kwargs)

    return _build_response(client=client, response=response)


async def asyncio(
    *,
    client: AuthenticatedClient,
    body: PosTicketRequest,
    idempotency_key: str,
) -> PosTicketResponse | ProblemDetail | None:
    """Crear un tiquete POS

     Valida la venta, le asigna el siguiente número del rango de tiquetes del emisor y la encola.
    Responde 202 con estado `RECEIVED`; Cetus firma el documento equivalente, lo envía a la DIAN y, si
    el comprador tiene correo, se lo entrega. Consulta el resultado con `GET /v1/pos-tickets/{id}` o con
    el webhook `pos_ticket.accepted`. Fuera del sandbox, el emisor necesita el software registrado ante
    la DIAN para el documento POS.

    Args:
        idempotency_key (str):
        body (PosTicketRequest): Un tiquete POS: el documento equivalente electrónico de una venta
            en caja.

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        PosTicketResponse | ProblemDetail
    """

    return (
        await asyncio_detailed(
            client=client,
            body=body,
            idempotency_key=idempotency_key,
        )
    ).parsed
