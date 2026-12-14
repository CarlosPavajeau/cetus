from __future__ import annotations

from collections.abc import Mapping
from typing import Any, Self, TypeVar, cast
from uuid import UUID

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..models.environment import Environment
from ..models.issuer_status import IssuerStatus

T = TypeVar("T", bound="PublicIssuerView")


@_attrs_define
class PublicIssuerView:
    """Un emisor de la cuenta en el ambiente de la llave.

    Attributes:
        id (UUID):
        environment (Environment): Ambiente, definido por la llave.

            - `LIVE`: Producción: documentos con validez fiscal.
            - `TEST`: Pruebas de habilitación ante la DIAN.
            - `SANDBOX`: Simulación de Cetus: nada llega a la DIAN.
        nit (str): NIT sin dígito de verificación.
        check_digit (str): Dígito de verificación del NIT.
        legal_name (str): Razón social o nombre, como figura en el RUT.
        trade_name (None | str): Nombre comercial, si tiene.
        status (IssuerStatus): Estado de configuración del emisor ante la DIAN.

            - `ONBOARDING`: En configuración: todavía no emite.
            - `TESTING`: En el set de pruebas de habilitación: emite solo con llaves `test`.
            - `ENABLED`: Habilitado: emite en su ambiente.
        ready_to_issue (bool): Si su estado le permite emitir con esta llave.
    """

    id: UUID
    environment: Environment
    nit: str
    check_digit: str
    legal_name: str
    trade_name: None | str
    status: IssuerStatus
    ready_to_issue: bool
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)

    def to_dict(self) -> dict[str, Any]:
        id = str(self.id)

        environment = self.environment.value

        nit = self.nit

        check_digit = self.check_digit

        legal_name = self.legal_name

        trade_name: None | str
        trade_name = self.trade_name

        status = self.status.value

        ready_to_issue = self.ready_to_issue

        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update(
            {
                "id": id,
                "environment": environment,
                "nit": nit,
                "checkDigit": check_digit,
                "legalName": legal_name,
                "tradeName": trade_name,
                "status": status,
                "readyToIssue": ready_to_issue,
            }
        )

        return field_dict

    @classmethod
    def from_dict(cls, src_dict: Mapping[str, Any]) -> Self:
        d = dict(src_dict)
        id = UUID(d.pop("id"))

        environment = Environment(d.pop("environment"))

        nit = d.pop("nit")

        check_digit = d.pop("checkDigit")

        legal_name = d.pop("legalName")

        def _parse_trade_name(data: object) -> None | str:
            if data is None:
                return data
            return cast(None | str, data)

        trade_name = _parse_trade_name(d.pop("tradeName"))

        status = IssuerStatus(d.pop("status"))

        ready_to_issue = d.pop("readyToIssue")

        public_issuer_view = cls(
            id=id,
            environment=environment,
            nit=nit,
            check_digit=check_digit,
            legal_name=legal_name,
            trade_name=trade_name,
            status=status,
            ready_to_issue=ready_to_issue,
        )

        public_issuer_view.additional_properties = d
        return public_issuer_view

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
