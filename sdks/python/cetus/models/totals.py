from __future__ import annotations

from collections.abc import Mapping
from typing import Any, Self, TypeVar

from attrs import define as _attrs_define
from attrs import field as _attrs_field

T = TypeVar("T", bound="Totals")


@_attrs_define
class Totals:
    """Totales del documento.

    Attributes:
        line_extension (float): Suma de las líneas, antes de impuestos.
        tax_exclusive (float): Base sobre la que se calculan los impuestos.
        tax_inclusive (float): Total con impuestos.
        payable (float): Total a pagar.
    """

    line_extension: float
    tax_exclusive: float
    tax_inclusive: float
    payable: float
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)

    def to_dict(self) -> dict[str, Any]:
        line_extension = self.line_extension

        tax_exclusive = self.tax_exclusive

        tax_inclusive = self.tax_inclusive

        payable = self.payable

        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update(
            {
                "lineExtension": line_extension,
                "taxExclusive": tax_exclusive,
                "taxInclusive": tax_inclusive,
                "payable": payable,
            }
        )

        return field_dict

    @classmethod
    def from_dict(cls, src_dict: Mapping[str, Any]) -> Self:
        d = dict(src_dict)
        line_extension = d.pop("lineExtension")

        tax_exclusive = d.pop("taxExclusive")

        tax_inclusive = d.pop("taxInclusive")

        payable = d.pop("payable")

        totals = cls(
            line_extension=line_extension,
            tax_exclusive=tax_exclusive,
            tax_inclusive=tax_inclusive,
            payable=payable,
        )

        totals.additional_properties = d
        return totals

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
