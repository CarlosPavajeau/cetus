"""The hand-written part of the SDK: the client factory, retries and typed errors around the generated code."""

from __future__ import annotations

import asyncio
import random
import time
import uuid
from typing import Any

import httpx

from .client import AuthenticatedClient

__version__ = "0.1.0"

DEFAULT_BASE_URL = "https://cetus-api.cantte.com"

_RETRIED_STATUSES = frozenset({429, 500, 502, 503, 504})
_SAFE_METHODS = frozenset({"GET", "HEAD", "PUT", "DELETE"})


class CetusApiError(Exception):
    """An answer outside 2xx. Decide on ``code``, which is stable; the message is for people and changes.

    A document the DIAN rejected is not an error: it comes back with ``status == REJECTED`` and
    ``dian.rules[].fix_hint``.
    """

    def __init__(self, status: int, problem: dict[str, Any], request_id: str | None) -> None:
        detail = problem.get("detail") or problem.get("title") or f"HTTP {status}"
        super().__init__(detail)
        self.status: int = status
        """The HTTP status."""
        self.code: str = problem.get("code") or "error"
        """The stable error code, such as ``invalid_request`` or ``rate_limited``."""
        self.message: str = detail
        self.errors: list[dict[str, Any]] = problem.get("errors") or []
        """The invalid fields (``field``, ``message``), only with ``invalid_request``."""
        self.request_id: str | None = request_id
        """The request's X-Request-Id, to quote to support."""
        self.problem: dict[str, Any] = problem
        """The whole problem detail, as the API sent it."""

    @classmethod
    def _from(cls, response: httpx.Response) -> CetusApiError:
        try:
            body = response.json()
        except ValueError:
            body = None
        problem = body if isinstance(body, dict) else {}
        return cls(response.status_code, problem, response.headers.get("x-request-id"))


def idempotency_key() -> str:
    """A new Idempotency-Key. Keep it with your order and send it again when you retry the same document."""
    return str(uuid.uuid4())


def _retryable(request: httpx.Request, status: int | None) -> bool:
    # A 429 was refused before it ran; GET, PUT, DELETE and creations under an Idempotency-Key give the same result
    # the second time. Anything else could create something twice.
    if status == 429:
        return True
    if status is not None and status not in _RETRIED_STATUSES:
        return False
    return request.method in _SAFE_METHODS or "idempotency-key" in request.headers


def _delay(attempt: int, response: httpx.Response | None, max_delay: float) -> float:
    retry_after = response.headers.get("retry-after") if response is not None else None
    try:
        wait = float(retry_after) if retry_after is not None else 0.0
    except ValueError:
        wait = 0.0
    if wait <= 0:
        wait = 0.5 * 2**attempt * (0.5 + random.random() / 2)
    return min(wait, max_delay)


class _Transport(httpx.BaseTransport):
    def __init__(self, inner: httpx.BaseTransport, max_retries: int, max_delay: float) -> None:
        self._inner = inner
        self._max_retries = max_retries
        self._max_delay = max_delay

    def handle_request(self, request: httpx.Request) -> httpx.Response:
        request.read()
        attempt = 0
        while True:
            last = attempt >= self._max_retries
            try:
                response = self._inner.handle_request(request)
            except httpx.TransportError:
                if last or not _retryable(request, None):
                    raise
                time.sleep(_delay(attempt, None, self._max_delay))
                attempt += 1
                continue
            if not last and _retryable(request, response.status_code):
                response.close()
                time.sleep(_delay(attempt, response, self._max_delay))
                attempt += 1
                continue
            if not response.is_success:
                response.read()
                response.request = request
                raise CetusApiError._from(response)
            return response

    def close(self) -> None:
        self._inner.close()


class _AsyncTransport(httpx.AsyncBaseTransport):
    def __init__(self, inner: httpx.AsyncBaseTransport, max_retries: int, max_delay: float) -> None:
        self._inner = inner
        self._max_retries = max_retries
        self._max_delay = max_delay

    async def handle_async_request(self, request: httpx.Request) -> httpx.Response:
        await request.aread()
        attempt = 0
        while True:
            last = attempt >= self._max_retries
            try:
                response = await self._inner.handle_async_request(request)
            except httpx.TransportError:
                if last or not _retryable(request, None):
                    raise
                await asyncio.sleep(_delay(attempt, None, self._max_delay))
                attempt += 1
                continue
            if not last and _retryable(request, response.status_code):
                await response.aclose()
                await asyncio.sleep(_delay(attempt, response, self._max_delay))
                attempt += 1
                continue
            if not response.is_success:
                await response.aread()
                response.request = request
                raise CetusApiError._from(response)
            return response

    async def aclose(self) -> None:
        await self._inner.aclose()


def create_client(
    api_key: str,
    *,
    base_url: str = DEFAULT_BASE_URL,
    max_retries: int = 2,
    max_retry_delay: float = 30.0,
    timeout: float = 30.0,
    transport: httpx.BaseTransport | None = None,
    async_transport: httpx.AsyncBaseTransport | None = None,
) -> AuthenticatedClient:
    """A client of the Cetus API, for the functions in ``cetus.api``.

    Every call returns the response body or raises :class:`CetusApiError`. After a 429, a 5xx or a network error it
    retries up to ``max_retries`` times, honoring Retry-After up to ``max_retry_delay`` seconds; a creation is retried
    only under an Idempotency-Key, so it never issues a document twice.

    ``transport`` and ``async_transport`` replace httpx's own, for proxies or tests.
    """
    if not api_key:
        raise ValueError("api_key is required")
    headers = {"Authorization": f"Bearer {api_key}", "User-Agent": f"cetus-sdk-python/{__version__}"}
    client = AuthenticatedClient(
        base_url=base_url, token=api_key, timeout=httpx.Timeout(timeout), raise_on_unexpected_status=True
    )
    client.set_httpx_client(
        httpx.Client(
            base_url=base_url,
            headers=headers,
            timeout=timeout,
            transport=_Transport(transport or httpx.HTTPTransport(), max_retries, max_retry_delay),
        )
    )
    client.set_async_httpx_client(
        httpx.AsyncClient(
            base_url=base_url,
            headers=headers,
            timeout=timeout,
            transport=_AsyncTransport(async_transport or httpx.AsyncHTTPTransport(), max_retries, max_retry_delay),
        )
    )
    return client
