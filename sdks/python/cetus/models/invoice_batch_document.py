from __future__ import annotations

from collections.abc import Mapping
from typing import Any, Self, TypeVar, cast
from uuid import UUID

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..models.document_status import DocumentStatus

T = TypeVar("T", bound="InvoiceBatchDocument")


@_attrs_define
class InvoiceBatchDocument:
    """La factura creada para un ítem del lote.

    Attributes:
        id (UUID):
        position (int): Posición del ítem en el lote, desde 0.
        reference (str): Tu referencia del ítem.
        number (str): Número con prefijo.
        status (DocumentStatus): Estado del documento ante la DIAN.

            - `RECEIVED`: Recibido y numerado; en cola.
            - `PROCESSING`: Cetus lo está generando, firmando o enviando.
            - `SUBMITTED`: Enviado; Cetus espera la respuesta de la DIAN.
            - `ACCEPTED`: La DIAN lo aceptó. Es definitivo.
            - `REJECTED`: La DIAN lo rechazó. Es definitivo: `dian.errors` dice por qué; corrige y emite un documento nuevo.
            - `FAILED`: Cetus dejó de intentarlo y llegó el webhook `*.failed`. Mientras reintenta, el documento sigue en
            `PROCESSING`. Si la DIAN responde después, pasa a `ACCEPTED` o `REJECTED` y llega su webhook.
        cufe (None | str): CUFE, cuando ya se generó.
        status_message (None | str): Mensaje de la DIAN si no fue aceptada.
    """

    id: UUID
    position: int
    reference: str
    number: str
    status: DocumentStatus
    cufe: None | str
    status_message: None | str
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)

    def to_dict(self) -> dict[str, Any]:
        id = str(self.id)

        position = self.position

        reference = self.reference

        number = self.number

        status = self.status.value

        cufe: None | str
        cufe = self.cufe

        status_message: None | str
        status_message = self.status_message

        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update(
            {
                "id": id,
                "position": position,
                "reference": reference,
                "number": number,
                "status": status,
                "cufe": cufe,
                "statusMessage": status_message,
            }
        )

        return field_dict

    @classmethod
    def from_dict(cls, src_dict: Mapping[str, Any]) -> Self:
        d = dict(src_dict)
        id = UUID(d.pop("id"))

        position = d.pop("position")

        reference = d.pop("reference")

        number = d.pop("number")

        status = DocumentStatus(d.pop("status"))

        def _parse_cufe(data: object) -> None | str:
            if data is None:
                return data
            return cast(None | str, data)

        cufe = _parse_cufe(d.pop("cufe"))

        def _parse_status_message(data: object) -> None | str:
            if data is None:
                return data
            return cast(None | str, data)

        status_message = _parse_status_message(d.pop("statusMessage"))

        invoice_batch_document = cls(
            id=id,
            position=position,
            reference=reference,
            number=number,
            status=status,
            cufe=cufe,
            status_message=status_message,
        )

        invoice_batch_document.additional_properties = d
        return invoice_batch_document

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
