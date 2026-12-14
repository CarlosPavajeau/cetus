from __future__ import annotations

from collections.abc import Mapping
from typing import Any, Self, TypeVar
from uuid import UUID

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..models.credit_note_concept import CreditNoteConcept
from ..models.document_status import DocumentStatus

T = TypeVar("T", bound="CreditNoteSummary")


@_attrs_define
class CreditNoteSummary:
    """Una nota crédito de la factura.

    Attributes:
        id (UUID):
        number (str): Número de la nota.
        status (DocumentStatus): Estado del documento ante la DIAN.

            - `RECEIVED`: Recibido y numerado; en cola.
            - `PROCESSING`: Cetus lo está generando, firmando o enviando.
            - `SUBMITTED`: Enviado; Cetus espera la respuesta de la DIAN.
            - `ACCEPTED`: La DIAN lo aceptó. Es definitivo.
            - `REJECTED`: La DIAN lo rechazó. Es definitivo: `dian.errors` dice por qué; corrige y emite un documento nuevo.
            - `FAILED`: Cetus dejó de intentarlo y llegó el webhook `*.failed`. Mientras reintenta, el documento sigue en
            `PROCESSING`. Si la DIAN responde después, pasa a `ACCEPTED` o `REJECTED` y llega su webhook.
        concept (CreditNoteConcept): Concepto de la nota crédito (tabla 13.2.4 del anexo).

            - `PARTIAL_RETURN`: Devolución parcial de los bienes y/o no aceptación parcial del servicio (1).
            - `CANCELLATION`: Anulación de factura electrónica (2).
            - `REBATE`: Rebaja o descuento parcial o total (3).
            - `PRICE_ADJUSTMENT`: Ajuste de precio (4).
            - `EARLY_PAYMENT_DISCOUNT`: Descuento comercial por pronto pago (5).
            - `VOLUME_DISCOUNT`: Descuento comercial por volumen de ventas (6).
        payable (float): Total de la nota.
    """

    id: UUID
    number: str
    status: DocumentStatus
    concept: CreditNoteConcept
    payable: float
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)

    def to_dict(self) -> dict[str, Any]:
        id = str(self.id)

        number = self.number

        status = self.status.value

        concept = self.concept.value

        payable = self.payable

        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update(
            {
                "id": id,
                "number": number,
                "status": status,
                "concept": concept,
                "payable": payable,
            }
        )

        return field_dict

    @classmethod
    def from_dict(cls, src_dict: Mapping[str, Any]) -> Self:
        d = dict(src_dict)
        id = UUID(d.pop("id"))

        number = d.pop("number")

        status = DocumentStatus(d.pop("status"))

        concept = CreditNoteConcept(d.pop("concept"))

        payable = d.pop("payable")

        credit_note_summary = cls(
            id=id,
            number=number,
            status=status,
            concept=concept,
            payable=payable,
        )

        credit_note_summary.additional_properties = d
        return credit_note_summary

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
