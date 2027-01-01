from http import HTTPStatus
from typing import Any
from urllib.parse import quote
from uuid import UUID

import httpx

from ... import errors
from ...client import AuthenticatedClient, Client
from ...models.document_file_response import DocumentFileResponse
from ...models.file_file import FileFile
from ...models.problem_detail import ProblemDetail
from ...types import Response


def _get_kwargs(
    id: UUID,
    file: FileFile,
) -> dict[str, Any]:

    _kwargs: dict[str, Any] = {
        "method": "get",
        "url": "/v1/pos-adjustment-notes/{id}/files/{file}".format(
            id=quote(str(id), safe=""),
            file=quote(str(file), safe=""),
        ),
    }

    return _kwargs


def _parse_response(
    *, client: AuthenticatedClient | Client, response: httpx.Response
) -> DocumentFileResponse | ProblemDetail | None:
    if response.status_code == 200:
        response_200 = DocumentFileResponse.from_dict(response.json())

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
) -> Response[DocumentFileResponse | ProblemDetail]:
    return Response(
        status_code=HTTPStatus(response.status_code),
        content=response.content,
        headers=response.headers,
        parsed=_parse_response(client=client, response=response),
    )


def sync_detailed(
    id: UUID,
    file: FileFile,
    *,
    client: AuthenticatedClient,
) -> Response[DocumentFileResponse | ProblemDetail]:
    """Descargar un archivo de la nota de ajuste POS

     Una URL temporal para descargar el XML firmado, el PDF o el AttachedDocument de la nota.

    Args:
        id (UUID):
        file (FileFile):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[DocumentFileResponse | ProblemDetail]
    """

    kwargs = _get_kwargs(
        id=id,
        file=file,
    )

    response = client.get_httpx_client().request(
        **kwargs,
    )

    return _build_response(client=client, response=response)


def sync(
    id: UUID,
    file: FileFile,
    *,
    client: AuthenticatedClient,
) -> DocumentFileResponse | ProblemDetail | None:
    """Descargar un archivo de la nota de ajuste POS

     Una URL temporal para descargar el XML firmado, el PDF o el AttachedDocument de la nota.

    Args:
        id (UUID):
        file (FileFile):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        DocumentFileResponse | ProblemDetail
    """

    return sync_detailed(
        id=id,
        file=file,
        client=client,
    ).parsed


async def asyncio_detailed(
    id: UUID,
    file: FileFile,
    *,
    client: AuthenticatedClient,
) -> Response[DocumentFileResponse | ProblemDetail]:
    """Descargar un archivo de la nota de ajuste POS

     Una URL temporal para descargar el XML firmado, el PDF o el AttachedDocument de la nota.

    Args:
        id (UUID):
        file (FileFile):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        Response[DocumentFileResponse | ProblemDetail]
    """

    kwargs = _get_kwargs(
        id=id,
        file=file,
    )

    response = await client.get_async_httpx_client().request(**kwargs)

    return _build_response(client=client, response=response)


async def asyncio(
    id: UUID,
    file: FileFile,
    *,
    client: AuthenticatedClient,
) -> DocumentFileResponse | ProblemDetail | None:
    """Descargar un archivo de la nota de ajuste POS

     Una URL temporal para descargar el XML firmado, el PDF o el AttachedDocument de la nota.

    Args:
        id (UUID):
        file (FileFile):

    Raises:
        errors.UnexpectedStatus: If the server returns an undocumented status code and Client.raise_on_unexpected_status is True.
        httpx.TimeoutException: If the request takes longer than Client.timeout.

    Returns:
        DocumentFileResponse | ProblemDetail
    """

    return (
        await asyncio_detailed(
            id=id,
            file=file,
            client=client,
        )
    ).parsed
