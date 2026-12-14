from http import HTTPStatus
from typing import Any

import httpx

from ... import errors
from ...client import AuthenticatedClient, Client
from ...models.batch_problem import BatchProblem
from ...models.invoice_batch_created import InvoiceBatchCreated
from ...models.invoice_batch_request import InvoiceBatchRequest
from ...models.problem_detail import ProblemDetail
from ...types import Response


def _get_kwargs(
    *,
    body: InvoiceBatchRequest,
    idempotency_key: str,
) -> dict[str, Any]:
    headers: dict[str, Any] = {}
    headers["Idempotency-Key"] = idempotency_key

    _kwargs: dict[str, Any] = {
        "method": "post",
        "url": "/v1/invoice-batches",
    }

    _kwargs["json"] = body.to_dict()

    headers["Content-Type"] = "application/json"

    _kwargs["headers"] = headers
    return _kwargs


def _parse_response(
    *, client: AuthenticatedClient | Client, response: httpx.Response
) -> BatchProblem | ProblemDetail | InvoiceBatchCreated | None:
    if response.status_code == 202:
        response_202 = InvoiceBatchCreated.from_dict(response.json())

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

    if response.status_code == 411:
        response_411 = ProblemDetail.from_dict(response.json())

        return response_411

    if response.status_code == 413:
        response_413 = ProblemDetail.from_dict(response.json())

        return response_413

    if response.status_code == 422:

        def _parse_response_422(data: object) -> BatchProblem | ProblemDetail:
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                response_422_type_0 = BatchProblem.from_dict(data)

                return response_422_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            if not isinstance(data, dict):
                raise TypeError()
            response_422_type_1 = ProblemDetail.from_dict(data)

            return response_422_type_1

        response_422 = _parse_response_422(response.json())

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
) -> Response[BatchProblem | ProblemDetail | InvoiceBatchCreated]:
    return Response(
        status_code=HTTPStatus(response.status_code),
        content=response.content,
        headers=response.headers,
        parsed=_parse_response(client=client, response=response),
    )


def sync_detailed(
    *,
    client: AuthenticatedClient,
    body: InvoiceBatchRequest,
    idempotency_key: str,
) -> Response[BatchProblem | ProblemDetail | InvoiceBatchCreated]:
    """Crear un lote de facturas

     Recibe hasta 1000 facturas de un mismo emisor y responde 202 antes de numerarlas. Valida todas al
    recibirlas: si alguna tiene errores, responde 422 con todos ellos y no guarda ninguna. Después,
    Cetus numera las facturas en el orden del lote y las envía a la DIAN en segundo plano. Sigue el
    avance con `GET /v1/invoice-batches/{id}` o con el webhook `batch.completed`.

    Args:
        idempotency_key (str):
        body (InvoiceBatchRequest): Facturas para emitir juntas. Cada una se valida al recibir el
            lote: si alguna tiene errores, no se guarda ninguna.

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[BatchProblem | ProblemDetail | InvoiceBatchCreated | ProblemDetail]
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
    body: InvoiceBatchRequest,
    idempotency_key: str,
) -> BatchProblem | ProblemDetail | InvoiceBatchCreated | None:
    """Crear un lote de facturas

     Recibe hasta 1000 facturas de un mismo emisor y responde 202 antes de numerarlas. Valida todas al
    recibirlas: si alguna tiene errores, responde 422 con todos ellos y no guarda ninguna. Después,
    Cetus numera las facturas en el orden del lote y las envía a la DIAN en segundo plano. Sigue el
    avance con `GET /v1/invoice-batches/{id}` o con el webhook `batch.completed`.

    Args:
        idempotency_key (str):
        body (InvoiceBatchRequest): Facturas para emitir juntas. Cada una se valida al recibir el
            lote: si alguna tiene errores, no se guarda ninguna.

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        BatchProblem | ProblemDetail | InvoiceBatchCreated | ProblemDetail
    """

    return sync_detailed(
        client=client,
        body=body,
        idempotency_key=idempotency_key,
    ).parsed


async def asyncio_detailed(
    *,
    client: AuthenticatedClient,
    body: InvoiceBatchRequest,
    idempotency_key: str,
) -> Response[BatchProblem | ProblemDetail | InvoiceBatchCreated]:
    """Crear un lote de facturas

     Recibe hasta 1000 facturas de un mismo emisor y responde 202 antes de numerarlas. Valida todas al
    recibirlas: si alguna tiene errores, responde 422 con todos ellos y no guarda ninguna. Después,
    Cetus numera las facturas en el orden del lote y las envía a la DIAN en segundo plano. Sigue el
    avance con `GET /v1/invoice-batches/{id}` o con el webhook `batch.completed`.

    Args:
        idempotency_key (str):
        body (InvoiceBatchRequest): Facturas para emitir juntas. Cada una se valida al recibir el
            lote: si alguna tiene errores, no se guarda ninguna.

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[BatchProblem | ProblemDetail | InvoiceBatchCreated | ProblemDetail]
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
    body: InvoiceBatchRequest,
    idempotency_key: str,
) -> BatchProblem | ProblemDetail | InvoiceBatchCreated | None:
    """Crear un lote de facturas

     Recibe hasta 1000 facturas de un mismo emisor y responde 202 antes de numerarlas. Valida todas al
    recibirlas: si alguna tiene errores, responde 422 con todos ellos y no guarda ninguna. Después,
    Cetus numera las facturas en el orden del lote y las envía a la DIAN en segundo plano. Sigue el
    avance con `GET /v1/invoice-batches/{id}` o con el webhook `batch.completed`.

    Args:
        idempotency_key (str):
        body (InvoiceBatchRequest): Facturas para emitir juntas. Cada una se valida al recibir el
            lote: si alguna tiene errores, no se guarda ninguna.

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        BatchProblem | ProblemDetail | InvoiceBatchCreated | ProblemDetail
    """

    return (
        await asyncio_detailed(
            client=client,
            body=body,
            idempotency_key=idempotency_key,
        )
    ).parsed
