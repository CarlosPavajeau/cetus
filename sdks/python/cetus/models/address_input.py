from __future__ import annotations

from collections.abc import Mapping
from typing import Any, Self, TypeVar

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

T = TypeVar("T", bound="AddressInput")


@_attrs_define
class AddressInput:
    """Una dirección. Los códigos son los de DIVIPOLA para Colombia.

    Attributes:
        municipality_code (str): Código DIVIPOLA del municipio (tabla 13.4.3 del anexo) cuando el país es `CO`.
        city_name (str): Nombre del municipio.
        department_code (str): Código DIVIPOLA del departamento: los dos primeros dígitos del municipio.
        department_name (str): Nombre del departamento.
        line (str): Dirección.
        postal_code (str | Unset): Código postal.
        country_code (str | Unset): País ISO 3166-1 alfa-2. Por defecto, `CO`.
        country_name (str | Unset): Nombre del país. Por defecto, Colombia.
    """

    municipality_code: str
    city_name: str
    department_code: str
    department_name: str
    line: str
    postal_code: str | Unset = UNSET
    country_code: str | Unset = UNSET
    country_name: str | Unset = UNSET
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)

    def to_dict(self) -> dict[str, Any]:
        municipality_code = self.municipality_code

        city_name = self.city_name

        department_code = self.department_code

        department_name = self.department_name

        line = self.line

        postal_code = self.postal_code

        country_code = self.country_code

        country_name = self.country_name

        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update(
            {
                "municipalityCode": municipality_code,
                "cityName": city_name,
                "departmentCode": department_code,
                "departmentName": department_name,
                "line": line,
            }
        )
        if postal_code is not UNSET:
            field_dict["postalCode"] = postal_code
        if country_code is not UNSET:
            field_dict["countryCode"] = country_code
        if country_name is not UNSET:
            field_dict["countryName"] = country_name

        return field_dict

    @classmethod
    def from_dict(cls, src_dict: Mapping[str, Any]) -> Self:
        d = dict(src_dict)
        municipality_code = d.pop("municipalityCode")

        city_name = d.pop("cityName")

        department_code = d.pop("departmentCode")

        department_name = d.pop("departmentName")

        line = d.pop("line")

        postal_code = d.pop("postalCode", UNSET)

        country_code = d.pop("countryCode", UNSET)

        country_name = d.pop("countryName", UNSET)

        address_input = cls(
            municipality_code=municipality_code,
            city_name=city_name,
            department_code=department_code,
            department_name=department_name,
            line=line,
            postal_code=postal_code,
            country_code=country_code,
            country_name=country_name,
        )

        address_input.additional_properties = d
        return address_input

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
