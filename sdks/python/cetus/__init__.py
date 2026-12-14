"""Client of the Cetus API (DIAN electronic invoicing).

    import cetus
    from cetus.api.invoices import create
    from cetus.models import InvoiceRequest

    client = cetus.create_client(api_key)
    invoice = create.sync(client=client, body=InvoiceRequest.from_dict(data), idempotency_key=order_id)

``cetus.api`` and ``cetus.models`` are generated from the public OpenAPI spec (scripts/generate.py).
"""

from ._core import DEFAULT_BASE_URL, CetusApiError, __version__, create_client, idempotency_key
from .client import AuthenticatedClient

__all__ = (
    "DEFAULT_BASE_URL",
    "AuthenticatedClient",
    "CetusApiError",
    "__version__",
    "create_client",
    "idempotency_key",
)
