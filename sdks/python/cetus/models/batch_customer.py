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


T = TypeVar("T", bound="BatchCustomer")


@_attrs_define
class BatchCustomer:
    """El adquiriente. Si su identificación está en el catálogo de clientes, los campos vacíos se toman de allí.

    Attributes:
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
        identification_number (str): Número de identificación, sin dígito de verificación: busca al cliente en el
            catálogo.
        person_type (PersonType | Unset): Tipo de persona.

            - `LEGAL_ENTITY`: Persona jurídica.
            - `NATURAL_PERSON`: Persona natural.
        check_digit (str | Unset): Dígito de verificación, solo para un NIT. Si lo envías, Cetus comprueba que
            corresponda; si no, lo calcula.
        legal_name (str | Unset): Razón social o nombre completo. Obligatorio si no está en el catálogo.
        trade_name (str | Unset): Nombre comercial.
        tax_level_codes (list[str] | Unset): Responsabilidades fiscales del RUT, como en `POST /v1/invoices`.
        tax_scheme (CustomerTaxScheme | Unset): Régimen de IVA del adquiriente.

            - `IVA`: Responsable de IVA.
            - `NOT_APPLICABLE`: No responsable de IVA.
        address (AddressInput | Unset): Una dirección. Los códigos son los de DIVIPOLA para Colombia.
        email (str | Unset): Correo al que Cetus entrega la factura cuando la DIAN la acepta.
        phone (str | Unset): Teléfono.
    """

    identification_type: IdentificationType
    identification_number: str
    person_type: PersonType | Unset = UNSET
    check_digit: str | Unset = UNSET
    legal_name: str | Unset = UNSET
    trade_name: str | Unset = UNSET
    tax_level_codes: list[str] | Unset = UNSET
    tax_scheme: CustomerTaxScheme | Unset = UNSET
    address: AddressInput | Unset = UNSET
    email: str | Unset = UNSET
    phone: str | Unset = UNSET
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)

    def to_dict(self) -> dict[str, Any]:
        identification_type = self.identification_type.value

        identification_number = self.identification_number

        person_type: str | Unset = UNSET
        if not isinstance(self.person_type, Unset):
            person_type = self.person_type.value

        check_digit = self.check_digit

        legal_name = self.legal_name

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
                "identificationType": identification_type,
                "identificationNumber": identification_number,
            }
        )
        if person_type is not UNSET:
            field_dict["personType"] = person_type
        if check_digit is not UNSET:
            field_dict["checkDigit"] = check_digit
        if legal_name is not UNSET:
            field_dict["legalName"] = legal_name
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
        identification_type = IdentificationType(d.pop("identificationType"))

        identification_number = d.pop("identificationNumber")

        _person_type = d.pop("personType", UNSET)
        person_type: PersonType | Unset
        if isinstance(_person_type, Unset):
            person_type = UNSET
        else:
            person_type = PersonType(_person_type)

        check_digit = d.pop("checkDigit", UNSET)

        legal_name = d.pop("legalName", UNSET)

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

        batch_customer = cls(
            identification_type=identification_type,
            identification_number=identification_number,
            person_type=person_type,
            check_digit=check_digit,
            legal_name=legal_name,
            trade_name=trade_name,
            tax_level_codes=tax_level_codes,
            tax_scheme=tax_scheme,
            address=address,
            email=email,
            phone=phone,
        )

        batch_customer.additional_properties = d
        return batch_customer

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
