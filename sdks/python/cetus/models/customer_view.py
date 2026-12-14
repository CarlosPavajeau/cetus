from __future__ import annotations

import datetime
from collections.abc import Mapping
from typing import TYPE_CHECKING, Any, Self, TypeVar, cast
from uuid import UUID

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..models.customer_view_tax_scheme import CustomerViewTaxScheme
from ..models.environment import Environment
from ..models.identification_type import IdentificationType
from ..models.person_type import PersonType

if TYPE_CHECKING:
    from ..models.address import Address


T = TypeVar("T", bound="CustomerView")


@_attrs_define
class CustomerView:
    """Un cliente guardado.

    Attributes:
        id (UUID):
        environment (Environment): Ambiente, definido por la llave.

            - `LIVE`: Producción: documentos con validez fiscal.
            - `TEST`: Pruebas de habilitación ante la DIAN.
            - `SANDBOX`: Simulación de Cetus: nada llega a la DIAN.
        person_type (PersonType): Tipo de persona.

            - `LEGAL_ENTITY`: Persona jurídica.
            - `NATURAL_PERSON`: Persona natural.
        identification_type (IdentificationType): Tipo de documento de identificación; entre paréntesis, su código DIAN.

            - `CIVIL_REGISTRY`: Registro civil (11).
            - `IDENTITY_CARD`: Tarjeta de identidad (12).
            - `CITIZEN_ID`: Cédula de ciudadanía (13).
            - `FOREIGNER_CARD`: Tarjeta de extranjería (21).
            - `FOREIGNER_ID`: Cédula de extranjería (22).
            - `NIT`: NIT (31).
            - `PASSPORT`: Pasaporte (41).
            - `FOREIGN_DOCUMENT`: Documento de identificación extranjero (42).
            - `PEP`: Permiso especial de permanencia (47).
            - `FOREIGN_NIT`: NIT de otro país (50).
            - `NUIP`: NUIP (91).
        identification_number (str): Número de identificación.
        check_digit (None | str): Dígito de verificación; solo para un NIT.
        legal_name (str): Razón social o nombre completo.
        trade_name (None | str): Nombre comercial.
        tax_level_codes (list[str]): Responsabilidades fiscales del RUT.
        tax_scheme (CustomerViewTaxScheme): Si es responsable de IVA.
        address (Address | None): Dirección.
        email (None | str): Correo de entrega de documentos.
        phone (None | str): Teléfono.
        created_at (datetime.datetime):
        updated_at (datetime.datetime):
    """

    id: UUID
    environment: Environment
    person_type: PersonType
    identification_type: IdentificationType
    identification_number: str
    check_digit: None | str
    legal_name: str
    trade_name: None | str
    tax_level_codes: list[str]
    tax_scheme: CustomerViewTaxScheme
    address: Address | None
    email: None | str
    phone: None | str
    created_at: datetime.datetime
    updated_at: datetime.datetime
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)

    def to_dict(self) -> dict[str, Any]:
        from ..models.address import Address

        id = str(self.id)

        environment = self.environment.value

        person_type = self.person_type.value

        identification_type = self.identification_type.value

        identification_number = self.identification_number

        check_digit: None | str
        check_digit = self.check_digit

        legal_name = self.legal_name

        trade_name: None | str
        trade_name = self.trade_name

        tax_level_codes = self.tax_level_codes

        tax_scheme = self.tax_scheme.value

        address: dict[str, Any] | None
        if isinstance(self.address, Address):
            address = self.address.to_dict()
        else:
            address = self.address

        email: None | str
        email = self.email

        phone: None | str
        phone = self.phone

        created_at = self.created_at.isoformat()

        updated_at = self.updated_at.isoformat()

        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update(
            {
                "id": id,
                "environment": environment,
                "personType": person_type,
                "identificationType": identification_type,
                "identificationNumber": identification_number,
                "checkDigit": check_digit,
                "legalName": legal_name,
                "tradeName": trade_name,
                "taxLevelCodes": tax_level_codes,
                "taxScheme": tax_scheme,
                "address": address,
                "email": email,
                "phone": phone,
                "createdAt": created_at,
                "updatedAt": updated_at,
            }
        )

        return field_dict

    @classmethod
    def from_dict(cls, src_dict: Mapping[str, Any]) -> Self:
        from ..models.address import Address

        d = dict(src_dict)
        id = UUID(d.pop("id"))

        environment = Environment(d.pop("environment"))

        person_type = PersonType(d.pop("personType"))

        identification_type = IdentificationType(d.pop("identificationType"))

        identification_number = d.pop("identificationNumber")

        def _parse_check_digit(data: object) -> None | str:
            if data is None:
                return data
            return cast(None | str, data)

        check_digit = _parse_check_digit(d.pop("checkDigit"))

        legal_name = d.pop("legalName")

        def _parse_trade_name(data: object) -> None | str:
            if data is None:
                return data
            return cast(None | str, data)

        trade_name = _parse_trade_name(d.pop("tradeName"))

        tax_level_codes = cast(list[str], d.pop("taxLevelCodes"))

        tax_scheme = CustomerViewTaxScheme(d.pop("taxScheme"))

        def _parse_address(data: object) -> Address | None:
            if data is None:
                return data
            try:
                if not isinstance(data, dict):
                    raise TypeError()
                address_type_0 = Address.from_dict(data)

                return address_type_0
            except (TypeError, ValueError, AttributeError, KeyError):
                pass
            return cast(Address | None, data)

        address = _parse_address(d.pop("address"))

        def _parse_email(data: object) -> None | str:
            if data is None:
                return data
            return cast(None | str, data)

        email = _parse_email(d.pop("email"))

        def _parse_phone(data: object) -> None | str:
            if data is None:
                return data
            return cast(None | str, data)

        phone = _parse_phone(d.pop("phone"))

        created_at = datetime.datetime.fromisoformat(d.pop("createdAt"))

        updated_at = datetime.datetime.fromisoformat(d.pop("updatedAt"))

        customer_view = cls(
            id=id,
            environment=environment,
            person_type=person_type,
            identification_type=identification_type,
            identification_number=identification_number,
            check_digit=check_digit,
            legal_name=legal_name,
            trade_name=trade_name,
            tax_level_codes=tax_level_codes,
            tax_scheme=tax_scheme,
            address=address,
            email=email,
            phone=phone,
            created_at=created_at,
            updated_at=updated_at,
        )

        customer_view.additional_properties = d
        return customer_view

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
