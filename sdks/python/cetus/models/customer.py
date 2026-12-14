from __future__ import annotations

from collections.abc import Mapping
from typing import TYPE_CHECKING, Any, Self, TypeVar, cast

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..models.customer_tax_scheme import CustomerTaxScheme
from ..models.identification_type import IdentificationType
from ..models.person_type import PersonType
from ..types import UNSET, Unset

if TYPE_CHECKING:
    from ..models.address_input import AddressInput


T = TypeVar("T", bound="Customer")


@_attrs_define
class Customer:
    """Un adquiriente: la persona o empresa a quien se le factura.

    Attributes:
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
        identification_number (str): Número de identificación, sin dígito de verificación.
        legal_name (str): Razón social o nombre completo.
        check_digit (str | Unset): Dígito de verificación, solo para un NIT. Si lo envías, Cetus comprueba que
            corresponda; si no, lo calcula.
        trade_name (str | Unset): Nombre comercial.
        tax_level_codes (list[str] | Unset): Responsabilidades fiscales del RUT (tabla 13.2.6.1 del anexo): `O-13` gran
            contribuyente, `O-15` autorretenedor, `O-23` agente de retención de IVA, `O-47` régimen simple, `R-99-PN` no
            responsable. Por defecto, `R-99-PN`.
        tax_scheme (CustomerTaxScheme | Unset): Régimen de IVA del adquiriente.

            - `IVA`: Responsable de IVA.
            - `NOT_APPLICABLE`: No responsable de IVA.
        address (AddressInput | Unset): Una dirección. Los códigos son los de DIVIPOLA para Colombia.
        email (str | Unset): Correo al que Cetus entrega la factura cuando la DIAN la acepta.
        phone (str | Unset): Teléfono.
    """

    person_type: PersonType
    identification_type: IdentificationType
    identification_number: str
    legal_name: str
    check_digit: str | Unset = UNSET
    trade_name: str | Unset = UNSET
    tax_level_codes: list[str] | Unset = UNSET
    tax_scheme: CustomerTaxScheme | Unset = UNSET
    address: AddressInput | Unset = UNSET
    email: str | Unset = UNSET
    phone: str | Unset = UNSET
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)

    def to_dict(self) -> dict[str, Any]:
        person_type = self.person_type.value

        identification_type = self.identification_type.value

        identification_number = self.identification_number

        legal_name = self.legal_name

        check_digit = self.check_digit

        trade_name = self.trade_name

        tax_level_codes: list[str] | Unset = UNSET
        if not isinstance(self.tax_level_codes, Unset):
            tax_level_codes = self.tax_level_codes

        tax_scheme: str | Unset = UNSET
        if not isinstance(self.tax_scheme, Unset):
            tax_scheme = self.tax_scheme.value

        address: dict[str, Any] | Unset = UNSET
        if not isinstance(self.address, Unset):
            address = self.address.to_dict()

        email = self.email

        phone = self.phone

        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update(
            {
                "personType": person_type,
                "identificationType": identification_type,
                "identificationNumber": identification_number,
                "legalName": legal_name,
            }
        )
        if check_digit is not UNSET:
            field_dict["checkDigit"] = check_digit
        if trade_name is not UNSET:
            field_dict["tradeName"] = trade_name
        if tax_level_codes is not UNSET:
            field_dict["taxLevelCodes"] = tax_level_codes
        if tax_scheme is not UNSET:
            field_dict["taxScheme"] = tax_scheme
        if address is not UNSET:
            field_dict["address"] = address
        if email is not UNSET:
            field_dict["email"] = email
        if phone is not UNSET:
            field_dict["phone"] = phone

        return field_dict

    @classmethod
    def from_dict(cls, src_dict: Mapping[str, Any]) -> Self:
        from ..models.address_input import AddressInput

        d = dict(src_dict)
        person_type = PersonType(d.pop("personType"))

        identification_type = IdentificationType(d.pop("identificationType"))

        identification_number = d.pop("identificationNumber")

        legal_name = d.pop("legalName")

        check_digit = d.pop("checkDigit", UNSET)

        trade_name = d.pop("tradeName", UNSET)

        tax_level_codes = cast(list[str], d.pop("taxLevelCodes", UNSET))

        _tax_scheme = d.pop("taxScheme", UNSET)
        tax_scheme: CustomerTaxScheme | Unset
        if isinstance(_tax_scheme, Unset):
            tax_scheme = UNSET
        else:
            tax_scheme = CustomerTaxScheme(_tax_scheme)

        _address = d.pop("address", UNSET)
        address: AddressInput | Unset
        if isinstance(_address, Unset):
            address = UNSET
        else:
            address = AddressInput.from_dict(_address)

        email = d.pop("email", UNSET)

        phone = d.pop("phone", UNSET)

        customer = cls(
            person_type=person_type,
            identification_type=identification_type,
            identification_number=identification_number,
            legal_name=legal_name,
            check_digit=check_digit,
            trade_name=trade_name,
            tax_level_codes=tax_level_codes,
            tax_scheme=tax_scheme,
            address=address,
            email=email,
            phone=phone,
        )

        customer.additional_properties = d
        return customer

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
