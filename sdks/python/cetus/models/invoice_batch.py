from __future__ import annotations

import datetime
from collections.abc import Mapping
from typing import TYPE_CHECKING, Any, Self, TypeVar, cast
from uuid import UUID

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..models.batch_status import BatchStatus
from ..models.environment import Environment

if TYPE_CHECKING:
    from ..models.invoice_batch_counts import InvoiceBatchCounts


T = TypeVar("T", bound="InvoiceBatch")


@_attrs_define
class InvoiceBatch:
    """Un lote de facturas y su avance.

    Attributes:
        id (UUID):
        issuer_id (UUID):
        environment (Environment): Ambiente, definido por la llave.

            - `LIVE`: Producción: documentos con validez fiscal.
            - `TEST`: Pruebas de habilitación ante la DIAN.
            - `SANDBOX`: Simulación de Cetus: nada llega a la DIAN.
        status (BatchStatus): Estado del lote: `RECEIVED` y `EXPANDING` mientras se crean los documentos, `PROCESSING`
            mientras la DIAN los valida; `COMPLETED`, `PARTIAL` y `FAILED` son finales.
        items (int): Cantidad de facturas del lote.
        counts (InvoiceBatchCounts): Los documentos del lote por estado. Suman `items` del lote.
        stop_reason (None | str): Por qué el lote dejó de crear documentos, como `insufficient_credits` o
            `numbering_range_insufficient`.
        created_at (datetime.datetime):
        expanded_at (datetime.datetime | None): Cuando terminó de crear documentos.
        completed_at (datetime.datetime | None): Cuando llegó a un estado final.
    """

    id: UUID
    issuer_id: UUID
    environment: Environment
    status: BatchStatus
    items: int
    counts: InvoiceBatchCounts
    stop_reason: None | str
    created_at: datetime.datetime
    expanded_at: datetime.datetime | None
    completed_at: datetime.datetime | None
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)

    def to_dict(self) -> dict[str, Any]:
        id = str(self.id)

        issuer_id = str(self.issuer_id)

        environment = self.environment.value

        status = self.status.value

        items = self.items

        counts = self.counts.to_dict()

        stop_reason: None | str
        stop_reason = self.stop_reason

        created_at = self.created_at.isoformat()

        expanded_at: None | str
        if isinstance(self.expanded_at, datetime.datetime):
            expanded_at = self.expanded_at.isoformat()
        else:
            expanded_at = self.expanded_at

        completed_at: None | str
        if isinstance(self.completed_at, datetime.datetime):
            completed_at = self.completed_at.isoformat()
        else:
            completed_at = self.completed_at

        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update(
            {
                "id": id,
                "issuerId": issuer_id,
                "environment": environment,
                "status": status,
                "items": items,
                "counts": counts,
                "stopReason": stop_reason,
                "createdAt": created_at,
                "expandedAt": expanded_at,
                "completedAt": completed_at,
            }
        )

        return field_dict

    @classmethod
    def from_dict(cls, src_dict: Mapping[str, Any]) -> Self:
        from ..models.invoice_batch_counts import InvoiceBatchCounts

        d = dict(src_dict)
        id = UUID(d.pop("id"))

        issuer_id = UUID(d.pop("issuerId"))

        environment = Environment(d.pop("environment"))

        status = BatchStatus(d.pop("status"))

        items = d.pop("items")

        counts = InvoiceBatchCounts.from_dict(d.pop("counts"))

        def _parse_stop_reason(data: object) -> None | str:
            if data is None:
                return data
            return cast(None | str, data)

        stop_reason = _parse_stop_reason(d.pop("stopReason"))

        created_at = datetime.datetime.fromisoformat(d.pop("createdAt"))

        def _parse_expanded_at(data: object) -> datetime.datetime | None:
            if data is None:
                return data
            try:
                if not isinstance(data, str):
                    raise TypeError()
                expanded_at_type_0 = datetime.datetime.fromisoformat(data)

                return expanded_at_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            return cast(datetime.datetime | None, data)

        expanded_at = _parse_expanded_at(d.pop("expandedAt"))

        def _parse_completed_at(data: object) -> datetime.datetime | None:
            if data is None:
                return data
            try:
                if not isinstance(data, str):
                    raise TypeError()
                completed_at_type_0 = datetime.datetime.fromisoformat(data)

                return completed_at_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            return cast(datetime.datetime | None, data)

        completed_at = _parse_completed_at(d.pop("completedAt"))

        invoice_batch = cls(
            id=id,
            issuer_id=issuer_id,
            environment=environment,
            status=status,
            items=items,
            counts=counts,
            stop_reason=stop_reason,
            created_at=created_at,
            expanded_at=expanded_at,
            completed_at=completed_at,
        )

        invoice_batch.additional_properties = d
        return invoice_batch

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
