from __future__ import annotations

from collections.abc import Mapping
from typing import Any, Self, TypeVar, cast

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..models.fix_in import FixIn

T = TypeVar("T", bound="FixHint")


@_attrs_define
class FixHint:
    """Pista para corregir una regla de la DIAN.

    Attributes:
        cause (str): Causa probable: qué revisa la regla.
        action (str): Qué hacer para corregirla.
        field (None | str): Campo de la petición afectado. Nulo si el dato no viaja en la petición.
        fix_in (FixIn | None): Dónde está el dato que hay que corregir. Nulo si está solo en la petición o no hay nada
            que corregir.
        docs_url (str): La regla en el catálogo de errores de la documentación.
    """

    cause: str
    action: str
    field: None | str
    fix_in: FixIn | None
    docs_url: str
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)

    def to_dict(self) -> dict[str, Any]:
        cause = self.cause

        action = self.action

        field: None | str
        field = self.field

        fix_in: None | str
        if isinstance(self.fix_in, FixIn):
            fix_in = self.fix_in.value
        else:
            fix_in = self.fix_in

        docs_url = self.docs_url

        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update(
            {
                "cause": cause,
                "action": action,
                "field": field,
                "fixIn": fix_in,
                "docsUrl": docs_url,
            }
        )

        return field_dict

    @classmethod
    def from_dict(cls, src_dict: Mapping[str, Any]) -> Self:
        d = dict(src_dict)
        cause = d.pop("cause")

        action = d.pop("action")

        def _parse_field(data: object) -> None | str:
            if data is None:
                return data
            return cast(None | str, data)

        field = _parse_field(d.pop("field"))

        def _parse_fix_in(data: object) -> FixIn | None:
            if data is None:
                return data
            try:
                if not isinstance(data, str):
                    raise TypeError()
                fix_in_type_0 = FixIn(data)

                return fix_in_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            return cast(FixIn | None, data)

        fix_in = _parse_fix_in(d.pop("fixIn"))

        docs_url = d.pop("docsUrl")

        fix_hint = cls(
            cause=cause,
            action=action,
            field=field,
            fix_in=fix_in,
            docs_url=docs_url,
        )

        fix_hint.additional_properties = d
        return fix_hint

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
