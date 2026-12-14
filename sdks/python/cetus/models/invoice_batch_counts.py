from __future__ import annotations

from collections.abc import Mapping
from typing import Any, Self, TypeVar

from attrs import define as _attrs_define
from attrs import field as _attrs_field

T = TypeVar("T", bound="InvoiceBatchCounts")


@_attrs_define
class InvoiceBatchCounts:
    """Los documentos del lote por estado. Suman `items` del lote.

    Attributes:
        accepted (int): Aceptados por la DIAN.
        rejected (int): Rechazados por la DIAN.
        failed (int): Fallidos: no se pudieron enviar a la DIAN.
        pending (int): Creados y todavía sin respuesta final de la DIAN.
        not_created (int): Facturas que todavía no tienen documento o que no lo tendrán, si el lote se detuvo.
    """

    accepted: int
    rejected: int
    failed: int
    pending: int
    not_created: int
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)

    def to_dict(self) -> dict[str, Any]:
        accepted = self.accepted

        rejected = self.rejected

        failed = self.failed

        pending = self.pending

        not_created = self.not_created

        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update(
            {
                "accepted": accepted,
                "rejected": rejected,
                "failed": failed,
                "pending": pending,
                "notCreated": not_created,
            }
        )

        return field_dict

    @classmethod
    def from_dict(cls, src_dict: Mapping[str, Any]) -> Self:
        d = dict(src_dict)
        accepted = d.pop("accepted")

        rejected = d.pop("rejected")

        failed = d.pop("failed")

        pending = d.pop("pending")

        not_created = d.pop("notCreated")

        invoice_batch_counts = cls(
            accepted=accepted,
            rejected=rejected,
            failed=failed,
            pending=pending,
            not_created=not_created,
        )

        invoice_batch_counts.additional_properties = d
        return invoice_batch_counts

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
