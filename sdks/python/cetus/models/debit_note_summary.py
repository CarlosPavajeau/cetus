from __future__ import annotations

from collections.abc import Mapping
from typing import Any, Self, TypeVar
from uuid import UUID

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..models.debit_note_concept import DebitNoteConcept
from ..models.document_status import DocumentStatus

T = TypeVar("T", bound="DebitNoteSummary")


@_attrs_define
class DebitNoteSummary:
    """Una nota débito de la factura.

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
        concept (DebitNoteConcept): Concepto de la nota débito (tabla 13.2.5 del anexo).

            - `INTEREST`: Intereses (1).
            - `EXPENSES`: Gastos por cobrar (2).
            - `VALUE_CHANGE`: Cambio del valor (3).
            - `OTHER`: Otros (4).
        payable (float): Total de la nota.
    """

    id: UUID
    number: str
    status: DocumentStatus
    concept: DebitNoteConcept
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

        concept = DebitNoteConcept(d.pop("concept"))

        payable = d.pop("payable")

        debit_note_summary = cls(
            id=id,
            number=number,
            status=status,
            concept=concept,
            payable=payable,
        )

        debit_note_summary.additional_properties = d
        return debit_note_summary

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
