from __future__ import annotations

import datetime
from collections.abc import Mapping
from typing import TYPE_CHECKING, Any, Self, TypeVar, cast
from uuid import UUID

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..models.document_status import DocumentStatus
from ..models.environment import Environment

if TYPE_CHECKING:
    from ..models.credit_note_summary import CreditNoteSummary
    from ..models.debit_note_summary import DebitNoteSummary
    from ..models.delivery_view import DeliveryView
    from ..models.dian import Dian
    from ..models.totals import Totals


T = TypeVar("T", bound="InvoiceResponse")


@_attrs_define
class InvoiceResponse:
    """
    Attributes:
        id (UUID):
        environment (Environment): Ambiente, definido por la llave.

            - `LIVE`: Producción: documentos con validez fiscal.
            - `TEST`: Pruebas de habilitación ante la DIAN.
            - `SANDBOX`: Simulación de Cetus: nada llega a la DIAN.
        issuer_id (UUID):
        number (str): Número completo, con el prefijo del rango.
        status (DocumentStatus): Estado del documento ante la DIAN.

            - `RECEIVED`: Recibido y numerado; en cola.
            - `PROCESSING`: Cetus lo está generando, firmando o enviando.
            - `SUBMITTED`: Enviado; Cetus espera la respuesta de la DIAN.
            - `ACCEPTED`: La DIAN lo aceptó. Es definitivo.
            - `REJECTED`: La DIAN lo rechazó. Es definitivo: `dian.errors` dice por qué; corrige y emite un documento nuevo.
            - `FAILED`: Cetus dejó de intentarlo y llegó el webhook `*.failed`. Mientras reintenta, el documento sigue en
            `PROCESSING`. Si la DIAN responde después, pasa a `ACCEPTED` o `REJECTED` y llega su webhook.
        cufe (None | str): CUFE: código único de la factura ante la DIAN. Nulo hasta que Cetus lo firma.
        issue_date (datetime.date):
        currency (str): Moneda ISO 4217.
        totals (Totals): Totales del documento.
        dian (Dian): Lo que respondió la DIAN. Todo es nulo o vacío mientras no responde.
        external_reference (None | str): Tu referencia, si la enviaste.
        created_at (datetime.datetime):
        credit_notes (list[CreditNoteSummary]): Notas crédito emitidas sobre la factura.
        debit_notes (list[DebitNoteSummary]): Notas débito emitidas sobre la factura.
        balance (float): Lo que todavía pueden acreditar las notas crédito: el total a pagar más las notas débito
            aceptadas, menos las notas crédito aceptadas o en proceso.
        deliveries (list[DeliveryView]): Entregas de la factura aceptada al cliente.
    """

    id: UUID
    environment: Environment
    issuer_id: UUID
    number: str
    status: DocumentStatus
    cufe: None | str
    issue_date: datetime.date
    currency: str
    totals: Totals
    dian: Dian
    external_reference: None | str
    created_at: datetime.datetime
    credit_notes: list[CreditNoteSummary]
    debit_notes: list[DebitNoteSummary]
    balance: float
    deliveries: list[DeliveryView]
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)

    def to_dict(self) -> dict[str, Any]:
        id = str(self.id)

        environment = self.environment.value

        issuer_id = str(self.issuer_id)

        number = self.number

        status = self.status.value

        cufe: None | str
        cufe = self.cufe

        issue_date = self.issue_date.isoformat()

        currency = self.currency

        totals = self.totals.to_dict()

        dian = self.dian.to_dict()

        external_reference: None | str
        external_reference = self.external_reference

        created_at = self.created_at.isoformat()

        credit_notes = []
        for credit_notes_item_data in self.credit_notes:
            credit_notes_item = credit_notes_item_data.to_dict()
            credit_notes.append(credit_notes_item)

        debit_notes = []
        for debit_notes_item_data in self.debit_notes:
            debit_notes_item = debit_notes_item_data.to_dict()
            debit_notes.append(debit_notes_item)

        balance = self.balance

        deliveries = []
        for deliveries_item_data in self.deliveries:
            deliveries_item = deliveries_item_data.to_dict()
            deliveries.append(deliveries_item)

        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update(
            {
                "id": id,
                "environment": environment,
                "issuerId": issuer_id,
                "number": number,
                "status": status,
                "cufe": cufe,
                "issueDate": issue_date,
                "currency": currency,
                "totals": totals,
                "dian": dian,
                "externalReference": external_reference,
                "createdAt": created_at,
                "creditNotes": credit_notes,
                "debitNotes": debit_notes,
                "balance": balance,
                "deliveries": deliveries,
            }
        )

        return field_dict

    @classmethod
    def from_dict(cls, src_dict: Mapping[str, Any]) -> Self:
        from ..models.credit_note_summary import CreditNoteSummary
        from ..models.debit_note_summary import DebitNoteSummary
        from ..models.delivery_view import DeliveryView
        from ..models.dian import Dian
        from ..models.totals import Totals

        d = dict(src_dict)
        id = UUID(d.pop("id"))

        environment = Environment(d.pop("environment"))

        issuer_id = UUID(d.pop("issuerId"))

        number = d.pop("number")

        status = DocumentStatus(d.pop("status"))

        def _parse_cufe(data: object) -> None | str:
            if data is None:
                return data
            return cast(None | str, data)

        cufe = _parse_cufe(d.pop("cufe"))

        issue_date = datetime.date.fromisoformat(d.pop("issueDate"))

        currency = d.pop("currency")

        totals = Totals.from_dict(d.pop("totals"))

        dian = Dian.from_dict(d.pop("dian"))

        def _parse_external_reference(data: object) -> None | str:
            if data is None:
                return data
            return cast(None | str, data)

        external_reference = _parse_external_reference(d.pop("externalReference"))

        created_at = datetime.datetime.fromisoformat(d.pop("createdAt"))

        credit_notes = []
        _credit_notes = d.pop("creditNotes")
        for credit_notes_item_data in _credit_notes:
            credit_notes_item = CreditNoteSummary.from_dict(credit_notes_item_data)

            credit_notes.append(credit_notes_item)

        debit_notes = []
        _debit_notes = d.pop("debitNotes")
        for debit_notes_item_data in _debit_notes:
            debit_notes_item = DebitNoteSummary.from_dict(debit_notes_item_data)

            debit_notes.append(debit_notes_item)

        balance = d.pop("balance")

        deliveries = []
        _deliveries = d.pop("deliveries")
        for deliveries_item_data in _deliveries:
            deliveries_item = DeliveryView.from_dict(deliveries_item_data)

            deliveries.append(deliveries_item)

        invoice_response = cls(
            id=id,
            environment=environment,
            issuer_id=issuer_id,
            number=number,
            status=status,
            cufe=cufe,
            issue_date=issue_date,
            currency=currency,
            totals=totals,
            dian=dian,
            external_reference=external_reference,
            created_at=created_at,
            credit_notes=credit_notes,
            debit_notes=debit_notes,
            balance=balance,
            deliveries=deliveries,
        )

        invoice_response.additional_properties = d
        return invoice_response

    @property
    def additional_keys(self) -> list[str]:
        return list(self.additional_properties.keys())

    def __getitem__(self, key: str) -> Any:
        return self.additional_properties[key]

    def __setitem__(self, key: str, value: Any) -> None:
        self.additional_properties[key] = value

    def __delitem__(self, key: str) -> None:
        del self.additional_properties[key]

    def __contains__(self, key: str) -> bool:
        return key in self.additional_properties
