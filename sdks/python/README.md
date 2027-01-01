# Cetus para Python

Cliente de la API pública de Cetus (`/v1`), generado de su especificación OpenAPI con
[openapi-python-client](https://github.com/openapi-generators/openapi-python-client). Necesita Python 3.11 o
superior.

```sh
pip install cetus-sdk
```

```python
import os

import cetus
from cetus.api.invoices import create, get
from cetus.models import DocumentStatus, InvoiceRequest

client = cetus.create_client(os.environ["CETUS_API_KEY"])

invoice = create.sync(
    client=client,
    body=InvoiceRequest.from_dict({"issuerId": issuer_id, "customer": customer, "lines": lines, "payment": payment}),
    idempotency_key=order.id,
)

current = get.sync(invoice.id, client=client)
if current.status == DocumentStatus.REJECTED:
    for rule in current.dian.rules:
        print(rule.code, rule.message, rule.fix_hint and rule.fix_hint.action)
```

- **Funciones**: una por operación en `cetus.api.<recurso>` (`invoices`, `credit_notes`, `debit_notes`,
  `pos_tickets`, `invoice_batches`, `customers`, `products`, `issuers`), cada una con `sync` y `asyncio`.
- **Llave**: la que creas en la consola. Su prefijo decide el ambiente (`cetus_sandbox_`, `cetus_test_`, `cetus_live_`).
- **Respuestas**: cada función devuelve el cuerpo como modelo de `cetus.models`. Fuera de 2xx lanza
  `cetus.CetusApiError` con `status`, `code` (decide según este campo), `errors` (los campos inválidos) y
  `request_id`.
- **Rechazos de la DIAN**: no son errores. La factura llega con `status == REJECTED` y, en `dian.rules`, cada regla
  con su `fix_hint`: causa, acción y el campo a corregir.
- **Reintentos**: repite hasta 2 veces (`max_retries`) tras un 429, un 5xx o un fallo de red, respetando
  `Retry-After`. Una creación solo se repite si lleva `idempotency_key`, así nunca emite dos documentos; un 429 se
  repite siempre, porque Cetus lo rechazó antes de procesarlo.
- **Idempotency-Key**: usa el identificador de tu pedido, o `cetus.idempotency_key()` si no tienes uno, y guárdalo
  para repetir la misma emisión.

Opciones de `create_client`: `base_url` (por defecto `https://cetus-api.cantte.com`), `max_retries`,
`max_retry_delay` y `timeout` en segundos, y `transport`/`async_transport` para un proxy o pruebas.

## Desarrollo

```sh
uv run pytest
uv run ruff check . && uv run ruff format --check .
mise run sdks   # desde la raíz del repositorio: regenera los dos SDK desde la especificación
CETUS_API_URL=http://localhost:8080 CETUS_API_KEY=cetus_sandbox_… uv run python tests/smoke.py   # contra una API real
```

`cetus/api`, `cetus/models`, `cetus/client.py`, `cetus/errors.py` y `cetus/types.py` son generados: no los edites. CI
falla si no coinciden con la especificación.
