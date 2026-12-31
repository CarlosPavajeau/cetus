from __future__ import annotations

from collections.abc import Mapping
from typing import Any, Self, TypeVar

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

T = TypeVar("T", bound="PosRegister")


@_attrs_define
class PosRegister:
    """Los datos de la caja que la DIAN exige en el tiquete.

    Attributes:
        plate (str): Placa o serial de la caja.
        location (str): Dónde está la caja.
        cashier (str): Nombre del cajero.
        sale_code (str): Código de la venta en tu sistema.
        type_ (str | Unset): Tipo de caja. Por defecto, `Caja`.
    """

    plate: str
    location: str
    cashier: str
    sale_code: str
    type_: str | Unset = UNSET
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)

    def to_dict(self) -> dict[str, Any]:
        plate = self.plate

        location = self.location

        cashier = self.cashier

        sale_code = self.sale_code

        type_ = self.type_

        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update(
            {
                "plate": plate,
                "location": location,
                "cashier": cashier,
                "saleCode": sale_code,
            }
        )
        if type_ is not UNSET:
            field_dict["type"] = type_

        return field_dict

    @classmethod
    def from_dict(cls, src_dict: Mapping[str, Any]) -> Self:
        d = dict(src_dict)
        plate = d.pop("plate")

        location = d.pop("location")

        cashier = d.pop("cashier")

        sale_code = d.pop("saleCode")

        type_ = d.pop("type", UNSET)

        pos_register = cls(
            plate=plate,
            location=location,
            cashier=cashier,
            sale_code=sale_code,
            type_=type_,
        )

        pos_register.additional_properties = d
        return pos_register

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
