import json
from pathlib import Path

import httpx
import pytest

import cetus
from cetus.api.customers import create as create_customer
from cetus.api.invoices import create as create_invoice
from cetus.api.invoices import get as get_invoice
from cetus.api.issuers import get as get_issuer
from cetus.api.issuers import list_ as list_issuers
from cetus.api.products import create as create_product
from cetus.models import (
    Customer,
    CustomerView,
    DianRuleKind,
    DocumentStatus,
    FixIn,
    InvoiceRequest,
    InvoiceResponse,
    ProductRequest,
    PublicIssuerView,
)

ISSUER = "6f1c2a3e-4b5d-4e6f-8a9b-0c1d2e3f4a5b"

Answer = httpx.Response | Exception


class Recorder:
    """A transport that records each request and answers from the list, in order."""

    def __init__(self, *answers: Answer) -> None:
        self.answers = list(answers)
        self.requests: list[httpx.Request] = []

    def __call__(self, request: httpx.Request) -> httpx.Response:
        request.read()
        self.requests.append(request)
        if not self.answers:
            raise AssertionError("unexpected request")
        answer = self.answers.pop(0)
        if isinstance(answer, Exception):
            raise answer
        return answer


def problem(status: int, code: str, **extra: object) -> httpx.Response:
    body = {"type": f"https://cetus-docs.cantte.com/errores#{code}", "title": "x", "status": status}
    return httpx.Response(status, json={**body, "instance": "/v1", "code": code, **extra})


def client(recorder: Recorder, max_retries: int = 2) -> cetus.AuthenticatedClient:
    return cetus.create_client(
        "cetus_sandbox_key",
        base_url="https://api.test",
        max_retries=max_retries,
        max_retry_delay=0.001,
        transport=httpx.MockTransport(recorder),
        async_transport=httpx.MockTransport(recorder),
    )


FIXTURES = Path(__file__).parent / "fixtures"


def fixture(name: str) -> dict:
    """A response of the real API, saved in tests/fixtures."""
    return json.loads((FIXTURES / f"{name}.json").read_text(encoding="utf-8"))


def invoice_request() -> InvoiceRequest:
    return InvoiceRequest.from_dict(
        {
            "issuerId": ISSUER,
            "customer": {
                "personType": "NATURAL_PERSON",
                "identificationType": "CITIZEN_ID",
                "identificationNumber": "1020304050",
                "legalName": "Ana",
            },
            "payment": {"method": "CASH", "meansCode": "10"},
            "lines": [{"itemCode": "S1", "description": "Servicio", "quantity": 1, "unitPrice": 100000}],
        }
    )


def customer() -> Customer:
    return Customer.from_dict(
        {
            "personType": "NATURAL_PERSON",
            "identificationType": "CITIZEN_ID",
            "identificationNumber": "1",
            "legalName": "A",
        }
    )


def test_sends_the_api_key_and_returns_the_parsed_body() -> None:
    recorder = Recorder(httpx.Response(200, json=fixture("issuer")))

    issuer = get_issuer.sync(ISSUER, client=client(recorder))

    assert issuer.legal_name == fixture("issuer")["legalName"]
    request = recorder.requests[0]
    assert str(request.url) == f"https://api.test/v1/issuers/{ISSUER}"
    assert request.headers["authorization"] == "Bearer cetus_sandbox_key"
    assert request.headers["user-agent"].startswith("cetus-sdk-python/")


def test_raises_cetus_api_error_with_the_code_the_fields_and_the_request_id() -> None:
    errors = [{"field": "legalName", "message": "must not be blank"}]
    recorder = Recorder(
        httpx.Response(
            400,
            json={
                "title": "Bad Request",
                "status": 400,
                "code": "invalid_request",
                "detail": "Invalid",
                "errors": errors,
            },
            headers={"X-Request-Id": "req-1"},
        )
    )

    with pytest.raises(cetus.CetusApiError) as raised:
        create_customer.sync(client=client(recorder), body=customer())

    error = raised.value
    assert (error.status, error.code, error.message, error.errors, error.request_id) == (
        400,
        "invalid_request",
        "Invalid",
        errors,
        "req-1",
    )
    assert len(recorder.requests) == 1, "a 400 is not retried"


def test_an_error_without_a_problem_body_still_raises() -> None:
    recorder = Recorder(httpx.Response(502, text="Bad Gateway"))

    with pytest.raises(cetus.CetusApiError) as raised:
        create_product.sync(
            client=client(recorder), body=ProductRequest.from_dict({"code": "A", "description": "A", "unitPrice": 1000})
        )

    assert (raised.value.status, raised.value.code) == (502, "error")


def test_retries_a_429_even_on_a_creation_without_idempotency_key() -> None:
    recorder = Recorder(problem(429, "rate_limited"), httpx.Response(201, json=fixture("customer")))

    create_customer.sync(client=client(recorder), body=customer())

    assert len(recorder.requests) == 2
    assert recorder.requests[0].content == recorder.requests[1].content


def test_retries_a_5xx_under_an_idempotency_key_with_the_same_key_and_body() -> None:
    key = cetus.idempotency_key()
    recorder = Recorder(
        problem(503, "unavailable"),
        httpx.ConnectError("refused"),
        httpx.Response(202, json=fixture("invoice-received")),
    )

    invoice = create_invoice.sync(client=client(recorder), body=invoice_request(), idempotency_key=key)

    assert str(invoice.id) == fixture("invoice-received")["id"]
    assert len(recorder.requests) == 3
    assert {r.headers["idempotency-key"] for r in recorder.requests} == {key}
    assert len({r.content for r in recorder.requests}) == 1
    assert json.loads(recorder.requests[0].content)["issuerId"] == ISSUER


@pytest.mark.parametrize("answer", [problem(500, "internal_error"), httpx.ConnectError("refused")])
def test_does_not_retry_a_creation_without_idempotency_key(answer: Answer) -> None:
    recorder = Recorder(answer)

    with pytest.raises((cetus.CetusApiError, httpx.ConnectError)):
        create_customer.sync(client=client(recorder), body=customer())

    assert len(recorder.requests) == 1


def test_gives_up_after_max_retries_and_raises_the_last_answer() -> None:
    recorder = Recorder(problem(502, "a"), problem(502, "b"), problem(502, "c"))

    with pytest.raises(cetus.CetusApiError) as raised:
        list_issuers.sync(client=client(recorder))

    assert raised.value.code == "c"
    assert len(recorder.requests) == 3


def test_sends_each_request_once_with_max_retries_0() -> None:
    recorder = Recorder(problem(429, "rate_limited"))

    with pytest.raises(cetus.CetusApiError):
        list_issuers.sync(client=client(recorder, max_retries=0))

    assert len(recorder.requests) == 1


async def _async_retry(recorder: Recorder) -> None:
    key = cetus.idempotency_key()
    await create_invoice.asyncio(client=client(recorder), body=invoice_request(), idempotency_key=key)


def test_the_async_client_retries_and_raises_the_same_way() -> None:
    import asyncio

    recorder = Recorder(problem(503, "unavailable"), httpx.Response(202, json=fixture("invoice-received")))
    asyncio.run(_async_retry(recorder))
    assert len(recorder.requests) == 2

    failing = Recorder(problem(422, "issuer_not_ready"))
    with pytest.raises(cetus.CetusApiError) as raised:
        asyncio.run(_async_retry(failing))
    assert raised.value.code == "issuer_not_ready"


@pytest.mark.parametrize("name", ["issuer", "customer", "invoice-received", "invoice-accepted", "invoice-rejected"])
def test_the_models_read_the_api_responses_back_unchanged(name: str) -> None:
    model = {"issuer": PublicIssuerView, "customer": CustomerView}.get(name, InvoiceResponse)

    assert model.from_dict(fixture(name)).to_dict() == _utc_offsets(fixture(name))


def _utc_offsets(value: object) -> object:
    """The models write a UTC time as +00:00 where the API writes Z."""
    if isinstance(value, dict):
        return {key: _utc_offsets(item) for key, item in value.items()}
    if isinstance(value, list):
        return [_utc_offsets(item) for item in value]
    if isinstance(value, str) and value.endswith("Z") and "T" in value:
        return value[:-1] + "+00:00"
    return value


def test_a_rejection_carries_each_rule_with_its_fix_hint() -> None:
    recorder = Recorder(httpx.Response(200, json=fixture("invoice-rejected")))

    invoice = get_invoice.sync(ISSUER, client=client(recorder))

    assert invoice.status == DocumentStatus.REJECTED
    [rule] = invoice.dian.rules
    assert (rule.code, rule.kind) == ("FAK26", DianRuleKind.REJECTION)
    assert rule.fix_hint.field == "customer.taxLevelCodes"
    assert rule.fix_hint.fix_in == FixIn.CUSTOMER
    assert rule.fix_hint.docs_url == "https://cetus-docs.cantte.com/errores#fak26"


def test_refuses_an_empty_api_key() -> None:
    with pytest.raises(ValueError):
        cetus.create_client("")
