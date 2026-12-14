from __future__ import annotations

from collections.abc import Mapping
from typing import TYPE_CHECKING, Any, Self, TypeVar, cast

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..models.dian_rule_kind import DianRuleKind

if TYPE_CHECKING:
    from ..models.fix_hint import FixHint


T = TypeVar("T", bound="DianRule")


@_attrs_define
class DianRule:
    """Una regla de la DIAN que el documento no cumplió.

    Attributes:
        code (str): Código de la regla.
        kind (DianRuleKind): Tipo de regla de la DIAN.

            - `REJECTION`: Rechazo: el documento no tiene validez.
            - `NOTIFICATION`: Notificación: no impide la aceptación.
        message (str): Mensaje de la DIAN.
        fix_hint (FixHint | None): Cómo corregirla. Nulo para las reglas que Cetus no explica.
    """

    code: str
    kind: DianRuleKind
    message: str
    fix_hint: FixHint | None
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)

    def to_dict(self) -> dict[str, Any]:
        from ..models.fix_hint import FixHint

        code = self.code

        kind = self.kind.value

        message = self.message

        fix_hint: dict[str, Any] | None
        if isinstance(self.fix_hint, FixHint):
            fix_hint = self.fix_hint.to_dict()
        else:
            fix_hint = self.fix_hint

        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update(
            {
                "code": code,
                "kind": kind,
                "message": message,
                "fixHint": fix_hint,
            }
        )

        return field_dict

    @classmethod
    def from_dict(cls, src_dict: Mapping[str, Any]) -> Self:
        from ..models.fix_hint import FixHint

        d = dict(src_dict)
        code = d.pop("code")

        kind = DianRuleKind(d.pop("kind"))

        message = d.pop("message")

        def _parse_fix_hint(data: object) -> FixHint | None:
            if data is None:
                return data
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                fix_hint_type_0 = FixHint.from_dict(data)

                return fix_hint_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            return cast(FixHint | None, data)

        fix_hint = _parse_fix_hint(d.pop("fixHint"))

        dian_rule = cls(
            code=code,
            kind=kind,
            message=message,
            fix_hint=fix_hint,
        )

        dian_rule.additional_properties = d
        return dian_rule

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
