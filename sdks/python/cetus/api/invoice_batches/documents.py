from http import HTTPStatus
from typing import Any
from urllib.parse import quote
from uuid import UUID

import httpx

from ... import errors
from ...client import AuthenticatedClient, Client
from ...models.document_status import DocumentStatus
from ...models.invoice_batch_document_page import InvoiceBatchDocumentPage
from ...models.problem_detail import ProblemDetail
from ...types import UNSET, Response, Unset


def _get_kwargs(
    id: UUID,
    *,
    after: int | Unset = UNSET,
    limit: int | Unset = 50,
    status: DocumentStatus | Unset = UNSET,
) -> dict[str, Any]:

    params: dict[str, Any] = {}

    params["after"] = after

    params["limit"] = limit

    json_status: str | Unset = UNSET
    if not isinstance(status, Unset):
        json_status = status.value

    params["status"] = json_status

    params = {k: v for k, v in params.items() if v is not UNSET and v is not None}

    _kwargs: dict[str, Any] = {
        "method": "get",
        "url": "/v1/invoice-batches/{id}/documents".format(
            id=quote(str(id), safe=""),
        ),
        "params": params,
    }

    return _kwargs


def _parse_response(
    *, client: AuthenticatedClient | Client, response: httpx.Response
) -> InvoiceBatchDocumentPage | ProblemDetail | None:
    if response.status_code == 200:
        response_200 = InvoiceBatchDocumentPage.from_dict(response.json())

        return response_200

    if response.status_code == 401:
        response_401 = ProblemDetail.from_dict(response.json())

        return response_401

    if response.status_code == 403:
        response_403 = ProblemDetail.from_dict(response.json())

        return response_403

    if response.status_code == 404:
        response_404 = ProblemDetail.from_dict(response.json())

        return response_404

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
) -> Response[InvoiceBatchDocumentPage | ProblemDetail]:
    return Response(
        status_code=HTTPStatus(response.status_code),
        content=response.content,
        headers=response.headers,
        parsed=_parse_response(client=client, response=response),
    )


def sync_detailed(
    id: UUID,
    *,
    client: AuthenticatedClient,
    after: int | Unset = UNSET,
    limit: int | Unset = 50,
    status: DocumentStatus | Unset = UNSET,
) -> Response[InvoiceBatchDocumentPage | ProblemDetail]:
    """Listar las facturas de un lote

     Las facturas que el lote ya creó, en el orden del lote, con su número y su estado ante la DIAN. Pasa
    `nextCursor` como `after` para pedir la siguiente página.

    Args:
        id (UUID):
        after (int | Unset):
        limit (int | Unset):  Default: 50.
        status (DocumentStatus | Unset): Estado del documento ante la DIAN.

            - `RECEIVED`: Recibido y numerado; en cola.
            - `PROCESSING`: Cetus lo está generando, firmando o enviando.
            - `SUBMITTED`: Enviado; Cetus espera la respuesta de la DIAN.
            - `ACCEPTED`: La DIAN lo aceptó. Es definitivo.
            - `REJECTED`: La DIAN lo rechazó. Es definitivo: `dian.errors` dice por qué; corrige y
            emite un documento nuevo.
            - `FAILED`: Cetus dejó de intentarlo y llegó el webhook `*.failed`. Mientras reintenta, el
            documento sigue en `PROCESSING`. Si la DIAN responde después, pasa a `ACCEPTED` o
            `REJECTED` y llega su webhook.

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[InvoiceBatchDocumentPage | ProblemDetail]
    """

    kwargs = _get_kwargs(
        id=id,
        after=after,
        limit=limit,
        status=status,
    )

    response = client.get_httpx_client().request(
        **kwargs,
    )

    return _build_response(client=client, response=response)


def sync(
    id: UUID,
    *,
    client: AuthenticatedClient,
    after: int | Unset = UNSET,
    limit: int | Unset = 50,
    status: DocumentStatus | Unset = UNSET,
) -> InvoiceBatchDocumentPage | ProblemDetail | None:
    """Listar las facturas de un lote

     Las facturas que el lote ya creó, en el orden del lote, con su número y su estado ante la DIAN. Pasa
    `nextCursor` como `after` para pedir la siguiente página.

    Args:
        id (UUID):
        after (int | Unset):
        limit (int | Unset):  Default: 50.
        status (DocumentStatus | Unset): Estado del documento ante la DIAN.

            - `RECEIVED`: Recibido y numerado; en cola.
            - `PROCESSING`: Cetus lo está generando, firmando o enviando.
            - `SUBMITTED`: Enviado; Cetus espera la respuesta de la DIAN.
            - `ACCEPTED`: La DIAN lo aceptó. Es definitivo.
            - `REJECTED`: La DIAN lo rechazó. Es definitivo: `dian.errors` dice por qué; corrige y
            emite un documento nuevo.
            - `FAILED`: Cetus dejó de intentarlo y llegó el webhook `*.failed`. Mientras reintenta, el
            documento sigue en `PROCESSING`. Si la DIAN responde después, pasa a `ACCEPTED` o
            `REJECTED` y llega su webhook.

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        InvoiceBatchDocumentPage | ProblemDetail
    """

    return sync_detailed(
        id=id,
        client=client,
        after=after,
        limit=limit,
        status=status,
    ).parsed


async def asyncio_detailed(
    id: UUID,
    *,
    client: AuthenticatedClient,
    after: int | Unset = UNSET,
    limit: int | Unset = 50,
    status: DocumentStatus | Unset = UNSET,
) -> Response[InvoiceBatchDocumentPage | ProblemDetail]:
    """Listar las facturas de un lote

     Las facturas que el lote ya creó, en el orden del lote, con su número y su estado ante la DIAN. Pasa
    `nextCursor` como `after` para pedir la siguiente página.

    Args:
        id (UUID):
        after (int | Unset):
        limit (int | Unset):  Default: 50.
        status (DocumentStatus | Unset): Estado del documento ante la DIAN.

            - `RECEIVED`: Recibido y numerado; en cola.
            - `PROCESSING`: Cetus lo está generando, firmando o enviando.
            - `SUBMITTED`: Enviado; Cetus espera la respuesta de la DIAN.
            - `ACCEPTED`: La DIAN lo aceptó. Es definitivo.
            - `REJECTED`: La DIAN lo rechazó. Es definitivo: `dian.errors` dice por qué; corrige y
            emite un documento nuevo.
            - `FAILED`: Cetus dejó de intentarlo y llegó el webhook `*.failed`. Mientras reintenta, el
            documento sigue en `PROCESSING`. Si la DIAN responde después, pasa a `ACCEPTED` o
            `REJECTED` y llega su webhook.

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[InvoiceBatchDocumentPage | ProblemDetail]
    """

    kwargs = _get_kwargs(
        id=id,
        after=after,
        limit=limit,
        status=status,
    )

    response = await client.get_async_httpx_client().request(**kwargs)

    return _build_response(client=client, response=response)


async def asyncio(
    id: UUID,
    *,
    client: AuthenticatedClient,
    after: int | Unset = UNSET,
    limit: int | Unset = 50,
    status: DocumentStatus | Unset = UNSET,
) -> InvoiceBatchDocumentPage | ProblemDetail | None:
    """Listar las facturas de un lote

     Las facturas que el lote ya creó, en el orden del lote, con su número y su estado ante la DIAN. Pasa
    `nextCursor` como `after` para pedir la siguiente página.

    Args:
        id (UUID):
        after (int | Unset):
        limit (int | Unset):  Default: 50.
        status (DocumentStatus | Unset): Estado del documento ante la DIAN.

            - `RECEIVED`: Recibido y numerado; en cola.
            - `PROCESSING`: Cetus lo está generando, firmando o enviando.
            - `SUBMITTED`: Enviado; Cetus espera la respuesta de la DIAN.
            - `ACCEPTED`: La DIAN lo aceptó. Es definitivo.
            - `REJECTED`: La DIAN lo rechazó. Es definitivo: `dian.errors` dice por qué; corrige y
            emite un documento nuevo.
            - `FAILED`: Cetus dejó de intentarlo y llegó el webhook `*.failed`. Mientras reintenta, el
            documento sigue en `PROCESSING`. Si la DIAN responde después, pasa a `ACCEPTED` o
            `REJECTED` y llega su webhook.

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        InvoiceBatchDocumentPage | ProblemDetail
    """

    return (
        await asyncio_detailed(
            id=id,
            client=client,
            after=after,
            limit=limit,
            status=status,
        )
    ).parsed
