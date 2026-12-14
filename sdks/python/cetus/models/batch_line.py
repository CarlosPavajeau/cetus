from __future__ import annotations

from collections.abc import Mapping
from typing import TYPE_CHECKING, Any, Self, TypeVar

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

if TYPE_CHECKING:
    from ..models.line_tax import LineTax


T = TypeVar("T", bound="BatchLine")


@_attrs_define
class BatchLine:
    """Una línea. Con un código del catálogo de productos, la descripción, la unidad, el precio y los impuestos vacíos se
    toman de allí.

        Attributes:
            quantity (float): Cantidad, mayor que cero.
            product_code (str | Unset): Código del producto: busca la línea en el catálogo. Sin él, el código de la línea es
                la referencia más su posición.
            description (str | Unset): Descripción. Obligatoria si el producto no está en el catálogo.
            unit_code (str | Unset): Código de unidad de medida de la DIAN (tabla 13.3.6 del anexo). Por defecto, `94`
                (unidad).
            unit_price (float | Unset): Precio unitario antes de impuestos. Obligatorio si el producto no está en el
                catálogo.
            taxes (list[LineTax] | Unset): Impuestos de la línea. Si el producto está en el catálogo y no los envías, se
                toman de allí.
    """

    quantity: float
    product_code: str | Unset = UNSET
    description: str | Unset = UNSET
    unit_code: str | Unset = UNSET
    unit_price: float | Unset = UNSET
    taxes: list[LineTax] | Unset = UNSET
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)

    def to_dict(self) -> dict[str, Any]:
        quantity = self.quantity

        product_code = self.product_code

        description = self.description

        unit_code = self.unit_code

        unit_price = self.unit_price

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
                "quantity": quantity,
            }
        )
        if product_code is not UNSET:
            field_dict["productCode"] = product_code
        if description is not UNSET:
            field_dict["description"] = description
        if unit_code is not UNSET:
            field_dict["unitCode"] = unit_code
        if unit_price is not UNSET:
            field_dict["unitPrice"] = unit_price
        if taxes is not UNSET:
            field_dict["taxes"] = taxes

        return field_dict

    @classmethod
    def from_dict(cls, src_dict: Mapping[str, Any]) -> Self:
        from ..models.line_tax import LineTax

        d = dict(src_dict)
        quantity = d.pop("quantity")

        product_code = d.pop("productCode", UNSET)

        description = d.pop("description", UNSET)

        unit_code = d.pop("unitCode", UNSET)

        unit_price = d.pop("unitPrice", UNSET)

        _taxes = d.pop("taxes", UNSET)
        taxes: list[LineTax] | Unset = UNSET
        if _taxes is not UNSET:
            taxes = []
            for taxes_item_data in _taxes:
                taxes_item = LineTax.from_dict(taxes_item_data)

                taxes.append(taxes_item)

        batch_line = cls(
            quantity=quantity,
            product_code=product_code,
            description=description,
            unit_code=unit_code,
            unit_price=unit_price,
            taxes=taxes,
        )

        batch_line.additional_properties = d
        return batch_line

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
