from __future__ import annotations

import datetime
from collections.abc import Mapping
from typing import TYPE_CHECKING, Any, Self, TypeVar
from uuid import UUID

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..models.environment import Environment

if TYPE_CHECKING:
    from ..models.product_tax import ProductTax


T = TypeVar("T", bound="ProductView")


@_attrs_define
class ProductView:
    """Un producto o servicio guardado.

    Attributes:
        id (UUID):
        environment (Environment): Ambiente, definido por la llave.

            - `LIVE`: Producción: documentos con validez fiscal.
            - `TEST`: Pruebas de habilitación ante la DIAN.
            - `SANDBOX`: Simulación de Cetus: nada llega a la DIAN.
        code (str): Tu código del producto.
        description (str): Descripción.
        unit_code (str): Código de unidad de medida de la DIAN.
        unit_price (float): Precio unitario antes de impuestos.
        taxes (list[ProductTax]): Impuestos por defecto; vacío si está excluido de impuestos.
        created_at (datetime.datetime):
        updated_at (datetime.datetime):
    """

    id: UUID
    environment: Environment
    code: str
    description: str
    unit_code: str
    unit_price: float
    taxes: list[ProductTax]
    created_at: datetime.datetime
    updated_at: datetime.datetime
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)

    def to_dict(self) -> dict[str, Any]:
        id = str(self.id)

        environment = self.environment.value

        code = self.code

        description = self.description

        unit_code = self.unit_code

        unit_price = self.unit_price

        taxes = []
        for taxes_item_data in self.taxes:
            taxes_item = taxes_item_data.to_dict()
            taxes.append(taxes_item)

        created_at = self.created_at.isoformat()

        updated_at = self.updated_at.isoformat()

        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update(
            {
                "id": id,
                "environment": environment,
                "code": code,
                "description": description,
                "unitCode": unit_code,
                "unitPrice": unit_price,
                "taxes": taxes,
                "createdAt": created_at,
                "updatedAt": updated_at,
            }
        )

        return field_dict

    @classmethod
    def from_dict(cls, src_dict: Mapping[str, Any]) -> Self:
        from ..models.product_tax import ProductTax

        d = dict(src_dict)
        id = UUID(d.pop("id"))

        environment = Environment(d.pop("environment"))

        code = d.pop("code")

        description = d.pop("description")

        unit_code = d.pop("unitCode")

        unit_price = d.pop("unitPrice")

        taxes = []
        _taxes = d.pop("taxes")
        for taxes_item_data in _taxes:
            taxes_item = ProductTax.from_dict(taxes_item_data)

            taxes.append(taxes_item)

        created_at = datetime.datetime.fromisoformat(d.pop("createdAt"))

        updated_at = datetime.datetime.fromisoformat(d.pop("updatedAt"))

        product_view = cls(
            id=id,
            environment=environment,
            code=code,
            description=description,
            unit_code=unit_code,
            unit_price=unit_price,
            taxes=taxes,
            created_at=created_at,
            updated_at=updated_at,
        )

        product_view.additional_properties = d
        return product_view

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
