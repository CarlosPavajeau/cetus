from __future__ import annotations

from collections.abc import Mapping
from typing import Any, Self, TypeVar

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..models.tax_type import TaxType

T = TypeVar("T", bound="LineTax")


@_attrs_define
class LineTax:
    """Un impuesto de una línea.

    Attributes:
        type_ (TaxType): Impuesto.

            - `IVA`: Impuesto al valor agregado.
            - `ICA`: Impuesto de industria y comercio.
            - `INC`: Impuesto nacional al consumo.
        percent (float): Tarifa en porcentaje: 19 para IVA del 19 %, 0 para exento.
    """

    type_: TaxType
    percent: float
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)

    def to_dict(self) -> dict[str, Any]:
        type_ = self.type_.value

        percent = self.percent

        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update(
            {
                "type": type_,
                "percent": percent,
            }
        )

        return field_dict

    @classmethod
    def from_dict(cls, src_dict: Mapping[str, Any]) -> Self:
        d = dict(src_dict)
        type_ = TaxType(d.pop("type"))

        percent = d.pop("percent")

        line_tax = cls(
            type_=type_,
            percent=percent,
        )

        line_tax.additional_properties = d
        return line_tax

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
