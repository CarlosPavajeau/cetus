from __future__ import annotations

import datetime
from collections.abc import Mapping
from typing import TYPE_CHECKING, Any, Self, TypeVar, cast
from uuid import UUID

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..models.document_status import DocumentStatus
from ..models.environment import Environment
from ..models.pos_adjustment_concept import PosAdjustmentConcept

if TYPE_CHECKING:
    from ..models.delivery_view import DeliveryView
    from ..models.dian import Dian
    from ..models.pos_ticket_ref import PosTicketRef
    from ..models.totals import Totals


T = TypeVar("T", bound="PosAdjustmentNoteResponse")


@_attrs_define
class PosAdjustmentNoteResponse:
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
        cude (None | str): CUDE: código único de la nota ante la DIAN. Nulo hasta que Cetus lo firma.
        qr_url (None | str): La dirección del código QR, para imprimirla en tu recibo. Nula mientras no hay CUDE.
        issue_date (datetime.date):
        currency (str): Moneda ISO 4217.
        pos_ticket (PosTicketRef): El tiquete que corrige una nota de ajuste.
        concept (PosAdjustmentConcept): Concepto de la nota de ajuste POS (tabla 16.6 del anexo del documento
            equivalente).

            - `PARTIAL_RETURN`: Devolución parcial de los bienes y/o no aceptación parcial del servicio (1).
            - `CANCELLATION`: Anulación del documento equivalente electrónico (2).
            - `REBATE`: Rebaja o descuento parcial o total (3).
            - `PRICE_ADJUSTMENT`: Ajuste de precio (4).
            - `OTHER`: Otros (5).
        description (str): Motivo de la nota, como lo enviaste.
        totals (Totals): Totales del documento.
        dian (Dian): Lo que respondió la DIAN. Todo es nulo o vacío mientras no responde.
        external_reference (None | str): Tu referencia, si la enviaste.
        created_at (datetime.datetime):
        deliveries (list[DeliveryView]): Entregas de la nota aceptada al comprador.
    """

    id: UUID
    environment: Environment
    issuer_id: UUID
    number: str
    status: DocumentStatus
    cude: None | str
    qr_url: None | str
    issue_date: datetime.date
    currency: str
    pos_ticket: PosTicketRef
    concept: PosAdjustmentConcept
    description: str
    totals: Totals
    dian: Dian
    external_reference: None | str
    created_at: datetime.datetime
    deliveries: list[DeliveryView]
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)

    def to_dict(self) -> dict[str, Any]:
        id = str(self.id)

        environment = self.environment.value

        issuer_id = str(self.issuer_id)

        number = self.number

        status = self.status.value

        cude: None | str
        cude = self.cude

        qr_url: None | str
        qr_url = self.qr_url

        issue_date = self.issue_date.isoformat()

        currency = self.currency

        pos_ticket = self.pos_ticket.to_dict()

        concept = self.concept.value

        description = self.description

        totals = self.totals.to_dict()

        dian = self.dian.to_dict()

        external_reference: None | str
        external_reference = self.external_reference

        created_at = self.created_at.isoformat()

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
                "cude": cude,
                "qrUrl": qr_url,
                "issueDate": issue_date,
                "currency": currency,
                "posTicket": pos_ticket,
                "concept": concept,
                "description": description,
                "totals": totals,
                "dian": dian,
                "externalReference": external_reference,
                "createdAt": created_at,
                "deliveries": deliveries,
            }
        )

        return field_dict

    @classmethod
    def from_dict(cls, src_dict: Mapping[str, Any]) -> Self:
        from ..models.delivery_view import DeliveryView
        from ..models.dian import Dian
        from ..models.pos_ticket_ref import PosTicketRef
        from ..models.totals import Totals

        d = dict(src_dict)
        id = UUID(d.pop("id"))

        environment = Environment(d.pop("environment"))

        issuer_id = UUID(d.pop("issuerId"))

        number = d.pop("number")

        status = DocumentStatus(d.pop("status"))

        def _parse_cude(data: object) -> None | str:
            if data is None:
                return data
            return cast(None | str, data)

        cude = _parse_cude(d.pop("cude"))

        def _parse_qr_url(data: object) -> None | str:
            if data is None:
                return data
            return cast(None | str, data)

        qr_url = _parse_qr_url(d.pop("qrUrl"))

        issue_date = datetime.date.fromisoformat(d.pop("issueDate"))

        currency = d.pop("currency")

        pos_ticket = PosTicketRef.from_dict(d.pop("posTicket"))

        concept = PosAdjustmentConcept(d.pop("concept"))

        description = d.pop("description")

        totals = Totals.from_dict(d.pop("totals"))

        dian = Dian.from_dict(d.pop("dian"))

        def _parse_external_reference(data: object) -> None | str:
            if data is None:
                return data
            return cast(None | str, data)

        external_reference = _parse_external_reference(d.pop("externalReference"))

        created_at = datetime.datetime.fromisoformat(d.pop("createdAt"))

        deliveries = []
        _deliveries = d.pop("deliveries")
        for deliveries_item_data in _deliveries:
            deliveries_item = DeliveryView.from_dict(deliveries_item_data)

            deliveries.append(deliveries_item)

        pos_adjustment_note_response = cls(
            id=id,
            environment=environment,
            issuer_id=issuer_id,
            number=number,
            status=status,
            cude=cude,
            qr_url=qr_url,
            issue_date=issue_date,
            currency=currency,
            pos_ticket=pos_ticket,
            concept=concept,
            description=description,
            totals=totals,
            dian=dian,
            external_reference=external_reference,
            created_at=created_at,
            deliveries=deliveries,
        )

        pos_adjustment_note_response.additional_properties = d
        return pos_adjustment_note_response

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
