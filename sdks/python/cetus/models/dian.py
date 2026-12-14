from __future__ import annotations

import datetime
from collections.abc import Mapping
from typing import TYPE_CHECKING, Any, Self, TypeVar, cast

from attrs import define as _attrs_define
from attrs import field as _attrs_field

if TYPE_CHECKING:
    from ..models.dian_rule import DianRule


T = TypeVar("T", bound="Dian")


@_attrs_define
class Dian:
    """Lo que respondió la DIAN. Todo es nulo o vacío mientras no responde.

    Attributes:
        status_code (None | str): Código de estado de la DIAN; `00` es procesado correctamente.
        status_message (None | str): Mensaje de estado de la DIAN.
        errors (list[str]): Rechazos y notificaciones de la DIAN, cada uno con su regla, por ejemplo `FAK26`. Una
            notificación no impide la aceptación.
        rules (list[DianRule]): Las reglas de `errors`, separadas en código, tipo y mensaje, con una pista para
            corregirlas. Los textos que no siguen el formato de regla de la DIAN solo están en `errors`.
        validated_at (datetime.datetime | None): Cuándo la DIAN lo validó.
    """

    status_code: None | str
    status_message: None | str
    errors: list[str]
    rules: list[DianRule]
    validated_at: datetime.datetime | None
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)

    def to_dict(self) -> dict[str, Any]:
        status_code: None | str
        status_code = self.status_code

        status_message: None | str
        status_message = self.status_message

        errors = self.errors

        rules = []
        for rules_item_data in self.rules:
            rules_item = rules_item_data.to_dict()
            rules.append(rules_item)

        validated_at: None | str
        if isinstance(self.validated_at, datetime.datetime):
            validated_at = self.validated_at.isoformat()
        else:
            validated_at = self.validated_at

        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update(
            {
                "statusCode": status_code,
                "statusMessage": status_message,
                "errors": errors,
                "rules": rules,
                "validatedAt": validated_at,
            }
        )

        return field_dict

    @classmethod
    def from_dict(cls, src_dict: Mapping[str, Any]) -> Self:
        from ..models.dian_rule import DianRule

        d = dict(src_dict)

        def _parse_status_code(data: object) -> None | str:
            if data is None:
                return data
            return cast(None | str, data)

        status_code = _parse_status_code(d.pop("statusCode"))

        def _parse_status_message(data: object) -> None | str:
            if data is None:
                return data
            return cast(None | str, data)

        status_message = _parse_status_message(d.pop("statusMessage"))

        errors = cast(list[str], d.pop("errors"))

        rules = []
        _rules = d.pop("rules")
        for rules_item_data in _rules:
            rules_item = DianRule.from_dict(rules_item_data)

            rules.append(rules_item)

        def _parse_validated_at(data: object) -> datetime.datetime | None:
            if data is None:
                return data
            try:
                if not isinstance(data, str):
                    raise TypeError()
                validated_at_type_0 = datetime.datetime.fromisoformat(data)

                return validated_at_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            return cast(datetime.datetime | None, data)

        validated_at = _parse_validated_at(d.pop("validatedAt"))

        dian = cls(
            status_code=status_code,
            status_message=status_message,
            errors=errors,
            rules=rules,
            validated_at=validated_at,
        )

        dian.additional_properties = d
        return dian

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
