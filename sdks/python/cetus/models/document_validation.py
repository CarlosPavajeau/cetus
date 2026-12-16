from __future__ import annotations

from collections.abc import Mapping
from typing import TYPE_CHECKING, Any, Self, TypeVar, cast
from uuid import UUID

from attrs import define as _attrs_define
from attrs import field as _attrs_field

if TYPE_CHECKING:
    from ..models.totals import Totals
    from ..models.validation_finding import ValidationFinding


T = TypeVar("T", bound="DocumentValidation")


@_attrs_define
class DocumentValidation:
    """Lo que Cetus encontró al revisar una factura o una nota sin emitirla.

    Attributes:
        valid (bool): Verdadero si ningún hallazgo es `ERROR`: la emisión la aceptaría ahora.
        issuer_id (None | UUID): Emisor con el que se revisó. Nulo si no se pudo determinar.
        totals (None | Totals): Totales que tendría el documento. Nulos si alguna línea no es válida o no hay líneas que
            calcular.
        findings (list[ValidationFinding]): Todo lo que Cetus encontró, no solo lo primero. Vacío si no hay nada que
            corregir.
    """

    valid: bool
    issuer_id: None | UUID
    totals: None | Totals
    findings: list[ValidationFinding]
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)

    def to_dict(self) -> dict[str, Any]:
        from ..models.totals import Totals

        valid = self.valid

        issuer_id: None | str
        if isinstance(self.issuer_id, UUID):
            issuer_id = str(self.issuer_id)
        else:
            issuer_id = self.issuer_id

        totals: dict[str, Any] | None
        if isinstance(self.totals, Totals):
            totals = self.totals.to_dict()
        else:
            totals = self.totals

        findings = []
        for findings_item_data in self.findings:
            findings_item = findings_item_data.to_dict()
            findings.append(findings_item)

        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update(
            {
                "valid": valid,
                "issuerId": issuer_id,
                "totals": totals,
                "findings": findings,
            }
        )

        return field_dict

    @classmethod
    def from_dict(cls, src_dict: Mapping[str, Any]) -> Self:
        from ..models.totals import Totals
        from ..models.validation_finding import ValidationFinding

        d = dict(src_dict)
        valid = d.pop("valid")

        def _parse_issuer_id(data: object) -> None | UUID:
            if data is None:
                return data
            try:
                if not isinstance(data, str):
                    raise TypeError()
                issuer_id_type_0 = UUID(data)

                return issuer_id_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            return cast(None | UUID, data)

        issuer_id = _parse_issuer_id(d.pop("issuerId"))

        def _parse_totals(data: object) -> None | Totals:
            if data is None:
                return data
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                totals_type_0 = Totals.from_dict(data)

                return totals_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            return cast(None | Totals, data)

        totals = _parse_totals(d.pop("totals"))

        findings = []
        _findings = d.pop("findings")
        for findings_item_data in _findings:
            findings_item = ValidationFinding.from_dict(findings_item_data)

            findings.append(findings_item)

        document_validation = cls(
            valid=valid,
            issuer_id=issuer_id,
            totals=totals,
            findings=findings,
        )

        document_validation.additional_properties = d
        return document_validation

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
