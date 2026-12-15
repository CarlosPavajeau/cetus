from __future__ import annotations

from collections.abc import Mapping
from typing import TYPE_CHECKING, Any, Self, TypeVar, cast

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..models.validation_severity import ValidationSeverity

if TYPE_CHECKING:
    from ..models.fix_hint import FixHint


T = TypeVar("T", bound="ValidationFinding")


@_attrs_define
class ValidationFinding:
    """Algo que impediría emitir el documento o que conviene corregir.

    Attributes:
        code (str): Código de error que respondería la emisión del documento, o el de la regla de la DIAN si la DIAN
            solo avisa.
        severity (ValidationSeverity): `ERROR` impide emitir el documento; `WARNING` no.
        message (str): Qué está mal.
        field (None | str): Campo de la petición afectado. Nulo si el dato no viaja en la petición.
        dian_rule (None | str): Regla de la DIAN que este hallazgo evita. Nula si la regla es solo de Cetus.
        fix_hint (FixHint | None): Cómo corregirlo. Nulo si la regla de la DIAN no tiene pista.
    """

    code: str
    severity: ValidationSeverity
    message: str
    field: None | str
    dian_rule: None | str
    fix_hint: FixHint | None
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)

    def to_dict(self) -> dict[str, Any]:
        from ..models.fix_hint import FixHint

        code = self.code

        severity = self.severity.value

        message = self.message

        field: None | str
        field = self.field

        dian_rule: None | str
        dian_rule = self.dian_rule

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
                "severity": severity,
                "message": message,
                "field": field,
                "dianRule": dian_rule,
                "fixHint": fix_hint,
            }
        )

        return field_dict

    @classmethod
    def from_dict(cls, src_dict: Mapping[str, Any]) -> Self:
        from ..models.fix_hint import FixHint

        d = dict(src_dict)
        code = d.pop("code")

        severity = ValidationSeverity(d.pop("severity"))

        message = d.pop("message")

        def _parse_field(data: object) -> None | str:
            if data is None:
                return data
            return cast(None | str, data)

        field = _parse_field(d.pop("field"))

        def _parse_dian_rule(data: object) -> None | str:
            if data is None:
                return data
            return cast(None | str, data)

        dian_rule = _parse_dian_rule(d.pop("dianRule"))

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

        validation_finding = cls(
            code=code,
            severity=severity,
            message=message,
            field=field,
            dian_rule=dian_rule,
            fix_hint=fix_hint,
        )

        validation_finding.additional_properties = d
        return validation_finding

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
