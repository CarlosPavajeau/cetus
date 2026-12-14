from __future__ import annotations

import datetime
from collections.abc import Mapping
from typing import Any, Self, TypeVar, cast
from uuid import UUID

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..models.channel import Channel
from ..models.delivery_status import DeliveryStatus

T = TypeVar("T", bound="DeliveryView")


@_attrs_define
class DeliveryView:
    """Una entrega del documento a su cliente.

    Attributes:
        id (UUID):
        channel (Channel): Canal de entrega.

            - `EMAIL`: Correo electrónico.
        recipient (None | str): Destinatario.
        status (DeliveryStatus): Estado de la entrega. `SKIPPED`, `BOUNCED`, `COMPLAINED` y `FAILED` significan que no
            llegó: entrega el documento por tu cuenta.

            - `PENDING`: En cola.
            - `SENT`: El proveedor de correo la recibió.
            - `DELIVERED`: Llegó al buzón del destinatario.
            - `BOUNCED`: Rebotó.
            - `COMPLAINED`: El destinatario la marcó como correo no deseado.
            - `SKIPPED`: No se envió: no había a quién enviarla.
            - `FAILED`: El proveedor de correo la rechazó.
        error (None | str): Por qué no se entregó, si no se entregó.
        sent_at (datetime.datetime | None): Cuándo se envió.
        last_event_at (datetime.datetime | None): Cuándo llegó el último evento del proveedor de correo.
    """

    id: UUID
    channel: Channel
    recipient: None | str
    status: DeliveryStatus
    error: None | str
    sent_at: datetime.datetime | None
    last_event_at: datetime.datetime | None
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)

    def to_dict(self) -> dict[str, Any]:
        id = str(self.id)

        channel = self.channel.value

        recipient: None | str
        recipient = self.recipient

        status = self.status.value

        error: None | str
        error = self.error

        sent_at: None | str
        if isinstance(self.sent_at, datetime.datetime):
            sent_at = self.sent_at.isoformat()
        else:
            sent_at = self.sent_at

        last_event_at: None | str
        if isinstance(self.last_event_at, datetime.datetime):
            last_event_at = self.last_event_at.isoformat()
        else:
            last_event_at = self.last_event_at

        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update(
            {
                "id": id,
                "channel": channel,
                "recipient": recipient,
                "status": status,
                "error": error,
                "sentAt": sent_at,
                "lastEventAt": last_event_at,
            }
        )

        return field_dict

    @classmethod
    def from_dict(cls, src_dict: Mapping[str, Any]) -> Self:
        d = dict(src_dict)
        id = UUID(d.pop("id"))

        channel = Channel(d.pop("channel"))

        def _parse_recipient(data: object) -> None | str:
            if data is None:
                return data
            return cast(None | str, data)

        recipient = _parse_recipient(d.pop("recipient"))

        status = DeliveryStatus(d.pop("status"))

        def _parse_error(data: object) -> None | str:
            if data is None:
                return data
            return cast(None | str, data)

        error = _parse_error(d.pop("error"))

        def _parse_sent_at(data: object) -> datetime.datetime | None:
            if data is None:
                return data
            try:
                if not isinstance(data, str):
                    raise TypeError()
                sent_at_type_0 = datetime.datetime.fromisoformat(data)

                return sent_at_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            return cast(datetime.datetime | None, data)

        sent_at = _parse_sent_at(d.pop("sentAt"))

        def _parse_last_event_at(data: object) -> datetime.datetime | None:
            if data is None:
                return data
            try:
                if not isinstance(data, str):
                    raise TypeError()
                last_event_at_type_0 = datetime.datetime.fromisoformat(data)

                return last_event_at_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            return cast(datetime.datetime | None, data)

        last_event_at = _parse_last_event_at(d.pop("lastEventAt"))

        delivery_view = cls(
            id=id,
            channel=channel,
            recipient=recipient,
            status=status,
            error=error,
            sent_at=sent_at,
            last_event_at=last_event_at,
        )

        delivery_view.additional_properties = d
        return delivery_view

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
