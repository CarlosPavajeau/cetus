from __future__ import annotations

from collections.abc import Mapping
from typing import TYPE_CHECKING, Any, Self, TypeVar

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

if TYPE_CHECKING:
    from ..models.line_tax import LineTax


T = TypeVar("T", bound="Line")


@_attrs_define
class Line:
    """Una línea del documento: un producto o servicio.

    Attributes:
        item_code (str): Tu código del producto o servicio.
        description (str): Descripción.
        quantity (float): Cantidad, mayor que cero.
        unit_price (float): Precio unitario antes de impuestos.
        unit_code (str | Unset): Código de unidad de medida de la DIAN (tabla 13.3.6 del anexo). Por defecto, `94`
            (unidad).
        taxes (list[LineTax] | Unset): Impuestos de la línea. Vacío o sin enviar si está excluida de impuestos.
    """

    item_code: str
    description: str
    quantity: float
    unit_price: float
    unit_code: str | Unset = UNSET
    taxes: list[LineTax] | Unset = UNSET
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)

    def to_dict(self) -> dict[str, Any]:
        item_code = self.item_code

        description = self.description

        quantity = self.quantity

        unit_price = self.unit_price

        unit_code = self.unit_code

        taxes: list[dict[str, Any]] | Unset = UNSET
        if not isinstance(self.taxes, Unset):
            taxes = []
            for taxes_item_data in self.taxes:
                taxes_item = taxes_item_data.to_dict()
                taxes.append(taxes_item)

        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update(
            {
                "itemCode": item_code,
                "description": description,
                "quantity": quantity,
                "unitPrice": unit_price,
            }
        )
        if unit_code is not UNSET:
            field_dict["unitCode"] = unit_code
        if taxes is not UNSET:
            field_dict["taxes"] = taxes

        return field_dict

    @classmethod
    def from_dict(cls, src_dict: Mapping[str, Any]) -> Self:
        from ..models.line_tax import LineTax

        d = dict(src_dict)
        item_code = d.pop("itemCode")

        description = d.pop("description")

        quantity = d.pop("quantity")

        unit_price = d.pop("unitPrice")

        unit_code = d.pop("unitCode", UNSET)

        _taxes = d.pop("taxes", UNSET)
        taxes: list[LineTax] | Unset = UNSET
        if _taxes is not UNSET:
            taxes = []
            for taxes_item_data in _taxes:
                taxes_item = LineTax.from_dict(taxes_item_data)

                taxes.append(taxes_item)

        line = cls(
            item_code=item_code,
            description=description,
            quantity=quantity,
            unit_price=unit_price,
            unit_code=unit_code,
            taxes=taxes,
        )

        line.additional_properties = d
        return line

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
