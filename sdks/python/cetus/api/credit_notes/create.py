from http import HTTPStatus
from typing import Any

import httpx

from ... import errors
from ...client import AuthenticatedClient, Client
from ...models.credit_note_request import CreditNoteRequest
from ...models.credit_note_response import CreditNoteResponse
from ...models.problem_detail import ProblemDetail
from ...types import Response


def _get_kwargs(
    *,
    body: CreditNoteRequest,
    idempotency_key: str,
) -> dict[str, Any]:
    headers: dict[str, Any] = {}
    headers["Idempotency-Key"] = idempotency_key

    _kwargs: dict[str, Any] = {
        "method": "post",
        "url": "/v1/credit-notes",
    }

    _kwargs["json"] = body.to_dict()

    headers["Content-Type"] = "application/json"

    _kwargs["headers"] = headers
    return _kwargs


def _parse_response(
    *, client: AuthenticatedClient | Client, response: httpx.Response
) -> CreditNoteResponse | ProblemDetail | None:
    if response.status_code == 202:
        response_202 = CreditNoteResponse.from_dict(response.json())

        return response_202

    if response.status_code == 400:
        response_400 = ProblemDetail.from_dict(response.json())

        return response_400

    if response.status_code == 401:
        response_401 = ProblemDetail.from_dict(response.json())

        return response_401

    if response.status_code == 403:
        response_403 = ProblemDetail.from_dict(response.json())

        return response_403

    if response.status_code == 404:
        response_404 = ProblemDetail.from_dict(response.json())

        return response_404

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
) -> Response[CreditNoteResponse | ProblemDetail]:
    return Response(
        status_code=HTTPStatus(response.status_code),
        content=response.content,
        headers=response.headers,
        parsed=_parse_response(client=client, response=response),
    )


def sync_detailed(
    *,
    client: AuthenticatedClient,
    body: CreditNoteRequest,
    idempotency_key: str,
) -> Response[CreditNoteResponse | ProblemDetail]:
    """Crear una nota crédito

     Emite una nota crédito sobre una factura aceptada por la DIAN, para anularla o disminuir su valor.
    El cliente, la moneda y el pago se toman de la factura. Responde 202 con estado `RECEIVED`; consulta
    el resultado con `GET /v1/credit-notes/{id}` o con el webhook `credit_note.accepted`.

    Args:
        idempotency_key (str):
        body (CreditNoteRequest):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[CreditNoteResponse | ProblemDetail]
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
    body: CreditNoteRequest,
    idempotency_key: str,
) -> CreditNoteResponse | ProblemDetail | None:
    """Crear una nota crédito

     Emite una nota crédito sobre una factura aceptada por la DIAN, para anularla o disminuir su valor.
    El cliente, la moneda y el pago se toman de la factura. Responde 202 con estado `RECEIVED`; consulta
    el resultado con `GET /v1/credit-notes/{id}` o con el webhook `credit_note.accepted`.

    Args:
        idempotency_key (str):
        body (CreditNoteRequest):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        CreditNoteResponse | ProblemDetail
    """

    return sync_detailed(
        client=client,
        body=body,
        idempotency_key=idempotency_key,
    ).parsed


async def asyncio_detailed(
    *,
    client: AuthenticatedClient,
    body: CreditNoteRequest,
    idempotency_key: str,
) -> Response[CreditNoteResponse | ProblemDetail]:
    """Crear una nota crédito

     Emite una nota crédito sobre una factura aceptada por la DIAN, para anularla o disminuir su valor.
    El cliente, la moneda y el pago se toman de la factura. Responde 202 con estado `RECEIVED`; consulta
    el resultado con `GET /v1/credit-notes/{id}` o con el webhook `credit_note.accepted`.

    Args:
        idempotency_key (str):
        body (CreditNoteRequest):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[CreditNoteResponse | ProblemDetail]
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
    body: CreditNoteRequest,
    idempotency_key: str,
) -> CreditNoteResponse | ProblemDetail | None:
    """Crear una nota crédito

     Emite una nota crédito sobre una factura aceptada por la DIAN, para anularla o disminuir su valor.
    El cliente, la moneda y el pago se toman de la factura. Responde 202 con estado `RECEIVED`; consulta
    el resultado con `GET /v1/credit-notes/{id}` o con el webhook `credit_note.accepted`.

    Args:
        idempotency_key (str):
        body (CreditNoteRequest):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        CreditNoteResponse | ProblemDetail
    """

    return (
        await asyncio_detailed(
            client=client,
            body=body,
            idempotency_key=idempotency_key,
        )
    ).parsed
