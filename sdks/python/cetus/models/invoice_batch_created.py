from __future__ import annotations

from collections.abc import Mapping
from typing import Any, Self, TypeVar
from uuid import UUID

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..models.batch_status import BatchStatus

T = TypeVar("T", bound="InvoiceBatchCreated")


@_attrs_define
class InvoiceBatchCreated:
    """El lote recibido, todavía sin documentos.

    Attributes:
        id (UUID):
        status (BatchStatus): Estado del lote: `RECEIVED` y `EXPANDING` mientras se crean los documentos, `PROCESSING`
            mientras la DIAN los valida; `COMPLETED`, `PARTIAL` y `FAILED` son finales.
        items (int): Cantidad de facturas del lote.
    """

    id: UUID
    status: BatchStatus
    items: int
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)

    def to_dict(self) -> dict[str, Any]:
        id = str(self.id)

        status = self.status.value

        items = self.items

        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update(
            {
                "id": id,
                "status": status,
                "items": items,
            }
        )

        return field_dict

    @classmethod
    def from_dict(cls, src_dict: Mapping[str, Any]) -> Self:
        d = dict(src_dict)
        id = UUID(d.pop("id"))

        status = BatchStatus(d.pop("status"))

        items = d.pop("items")

        invoice_batch_created = cls(
            id=id,
            status=status,
            items=items,
        )

        invoice_batch_created.additional_properties = d
        return invoice_batch_created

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
