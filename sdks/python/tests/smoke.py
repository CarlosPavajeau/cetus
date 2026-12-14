"""Runs the SDK against a real API: issuers, an invoice under an Idempotency-Key (sent twice), its final status and
XML, a customer's create/get/delete and a typed 404.

    CETUS_API_URL=http://localhost:8180 CETUS_API_KEY=cetus_… uv run python tests/smoke.py
"""

import os
import time

import cetus
from cetus.api.customers import create as create_customer
from cetus.api.customers import delete as delete_customer
from cetus.api.customers import get as get_customer
from cetus.api.invoices import create as create_invoice
from cetus.api.invoices import file as invoice_file
from cetus.api.invoices import get as get_invoice
from cetus.api.issuers import list_ as list_issuers
from cetus.models import Customer, DocumentStatus, FileFile, InvoiceRequest

FINAL = {DocumentStatus.ACCEPTED, DocumentStatus.REJECTED, DocumentStatus.FAILED}

client = cetus.create_client(
    os.environ["CETUS_API_KEY"], base_url=os.environ.get("CETUS_API_URL", cetus.DEFAULT_BASE_URL)
)

issuers = list_issuers.sync(client=client)
assert issuers, "the account has no issuer"
issuer = issuers[0]
print(f"issuer {issuer.id}")

body = InvoiceRequest.from_dict(
    {
        "issuerId": str(issuer.id),
        "customer": {
            "personType": "NATURAL_PERSON",
            "identificationType": "CITIZEN_ID",
            "identificationNumber": "1020304050",
            "legalName": "Cliente SDK",
        },
        "payment": {"method": "CASH", "meansCode": "10"},
        "lines": [
            {
                "itemCode": "SERV-1",
                "description": "Servicio",
                "quantity": 1,
                "unitPrice": 100000,
                "taxes": [{"type": "IVA", "percent": 19}],
            }
        ],
    }
)
key = cetus.idempotency_key()
created = create_invoice.sync(client=client, body=body, idempotency_key=key)
replayed = create_invoice.sync(client=client, body=body, idempotency_key=key)
assert replayed.id == created.id, "the same Idempotency-Key must return the same invoice"
print(f"invoice {created.id} {created.status}")

invoice = created
for _ in range(60):
    if invoice.status in FINAL:
        break
    time.sleep(1)
    invoice = get_invoice.sync(created.id, client=client)
print(f"invoice {invoice.id} {invoice.status} {invoice.number or ''}")
if invoice.status == DocumentStatus.ACCEPTED:
    xml = invoice_file.sync(invoice.id, FileFile.XML, client=client)
    assert xml.url, "no XML URL"
    print("xml url ok")
else:
    print(invoice.dian.to_dict() if invoice.dian else None)

customer = create_customer.sync(
    client=client,
    body=Customer.from_dict(
        {
            "personType": "NATURAL_PERSON",
            "identificationType": "CITIZEN_ID",
            "identificationNumber": str(time.time_ns())[-10:],
            "legalName": "Cliente SDK",
        }
    ),
)
assert get_customer.sync(customer.id, client=client).legal_name == "Cliente SDK"
delete_customer.sync_detailed(customer.id, client=client)
print(f"customer {customer.id} created, read and deleted")

try:
    get_customer.sync(customer.id, client=client)
    raise AssertionError("expected a 404")
except cetus.CetusApiError as error:
    assert error.status == 404, error
    print(f"404 → {error.code}")
print("smoke ok")
