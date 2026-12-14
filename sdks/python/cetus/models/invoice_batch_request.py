from __future__ import annotations

from collections.abc import Mapping
from typing import TYPE_CHECKING, Any, Self, TypeVar
from uuid import UUID

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

if TYPE_CHECKING:
    from ..models.batch_item import BatchItem


T = TypeVar("T", bound="InvoiceBatchRequest")


@_attrs_define
class InvoiceBatchRequest:
    """Facturas para emitir juntas. Cada una se valida al recibir el lote: si alguna tiene errores, no se guarda ninguna.

    Attributes:
        items (list[BatchItem]): De 1 a 1000 facturas.
        issuer_id (UUID | Unset):
    """

    items: list[BatchItem]
    issuer_id: UUID | Unset = UNSET
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)

    def to_dict(self) -> dict[str, Any]:
        items = []
        for items_item_data in self.items:
            items_item = items_item_data.to_dict()
            items.append(items_item)

        issuer_id: str | Unset = UNSET
        if not isinstance(self.issuer_id, Unset):
            issuer_id = str(self.issuer_id)

        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update(
            {
                "items": items,
            }
        )
        if issuer_id is not UNSET:
            field_dict["issuerId"] = issuer_id

        return field_dict

    @classmethod
    def from_dict(cls, src_dict: Mapping[str, Any]) -> Self:
        from ..models.batch_item import BatchItem

        d = dict(src_dict)
        items = []
        _items = d.pop("items")
        for items_item_data in _items:
            items_item = BatchItem.from_dict(items_item_data)

            items.append(items_item)

        _issuer_id = d.pop("issuerId", UNSET)
        issuer_id: UUID | Unset
        if isinstance(_issuer_id, Unset):
            issuer_id = UNSET
        else:
            issuer_id = UUID(_issuer_id)

        invoice_batch_request = cls(
            items=items,
            issuer_id=issuer_id,
        )

        invoice_batch_request.additional_properties = d
        return invoice_batch_request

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
