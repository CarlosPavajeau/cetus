from __future__ import annotations

from collections.abc import Mapping
from typing import Any, Self, TypeVar, cast

from attrs import define as _attrs_define
from attrs import field as _attrs_field

T = TypeVar("T", bound="Address")


@_attrs_define
class Address:
    """
    Attributes:
        municipality_code (str): Código DIVIPOLA del municipio.
        city_name (str): Nombre del municipio.
        department_code (str): Código DIVIPOLA del departamento.
        department_name (str): Nombre del departamento.
        postal_code (None | str): Código postal.
        line (str): Dirección.
        country_code (str): País ISO 3166-1 alfa-2.
        country_name (str): Nombre del país.
    """

    municipality_code: str
    city_name: str
    department_code: str
    department_name: str
    postal_code: None | str
    line: str
    country_code: str
    country_name: str
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)

    def to_dict(self) -> dict[str, Any]:
        municipality_code = self.municipality_code

        city_name = self.city_name

        department_code = self.department_code

        department_name = self.department_name

        postal_code: None | str
        postal_code = self.postal_code

        line = self.line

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
                "postalCode": postal_code,
                "line": line,
                "countryCode": country_code,
                "countryName": country_name,
            }
        )

        return field_dict

    @classmethod
    def from_dict(cls, src_dict: Mapping[str, Any]) -> Self:
        d = dict(src_dict)
        municipality_code = d.pop("municipalityCode")

        city_name = d.pop("cityName")

        department_code = d.pop("departmentCode")

        department_name = d.pop("departmentName")

        def _parse_postal_code(data: object) -> None | str:
            if data is None:
                return data
            return cast(None | str, data)

        postal_code = _parse_postal_code(d.pop("postalCode"))

        line = d.pop("line")

        country_code = d.pop("countryCode")

        country_name = d.pop("countryName")

        address = cls(
            municipality_code=municipality_code,
            city_name=city_name,
            department_code=department_code,
            department_name=department_name,
            postal_code=postal_code,
            line=line,
            country_code=country_code,
            country_name=country_name,
        )

        address.additional_properties = d
        return address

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
