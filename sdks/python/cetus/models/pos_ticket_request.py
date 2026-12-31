from __future__ import annotations

from collections.abc import Mapping
from typing import TYPE_CHECKING, Any, Self, TypeVar, cast
from uuid import UUID

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

if TYPE_CHECKING:
    from ..models.customer import Customer
    from ..models.line import Line
    from ..models.payment import Payment
    from ..models.pos_register import PosRegister


T = TypeVar("T", bound="PosTicketRequest")


@_attrs_define
class PosTicketRequest:
    """Un tiquete POS: el documento equivalente electrónico de una venta en caja.

    Attributes:
        register (PosRegister): Los datos de la caja que la DIAN exige en el tiquete.
        payment (Payment): Cómo se paga la factura.
        lines (list[Line]): Lo que se vende, de 1 a 500 líneas.
        issuer_id (UUID | Unset):
        external_reference (str | Unset): Tu referencia, por ejemplo el número de la venta. Vuelve en las respuestas y
            los webhooks.
        currency (str | Unset): Moneda ISO 4217. Por ahora solo `COP`, el valor por defecto.
        customer (Customer | Unset): Un adquiriente: la persona o empresa a quien se le factura.
        buyer_points (int | Unset): Puntos acumulados por el comprador, si tienes un programa. Por defecto, 0.
        notes (list[str] | Unset): Notas libres que aparecen en el documento.
    """

    register: PosRegister
    payment: Payment
    lines: list[Line]
    issuer_id: UUID | Unset = UNSET
    external_reference: str | Unset = UNSET
    currency: str | Unset = UNSET
    customer: Customer | Unset = UNSET
    buyer_points: int | Unset = UNSET
    notes: list[str] | Unset = UNSET
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)

    def to_dict(self) -> dict[str, Any]:
        register = self.register.to_dict()

        payment = self.payment.to_dict()

        lines = []
        for lines_item_data in self.lines:
            lines_item = lines_item_data.to_dict()
            lines.append(lines_item)

        issuer_id: str | Unset = UNSET
        if not isinstance(self.issuer_id, Unset):
            issuer_id = str(self.issuer_id)

        external_reference = self.external_reference

        currency = self.currency

        customer: dict[str, Any] | Unset = UNSET
        if not isinstance(self.customer, Unset):
            customer = self.customer.to_dict()

        buyer_points = self.buyer_points

        notes: list[str] | Unset = UNSET
        if not isinstance(self.notes, Unset):
            notes = self.notes

        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update(
            {
                "register": register,
                "payment": payment,
                "lines": lines,
            }
        )
        if issuer_id is not UNSET:
            field_dict["issuerId"] = issuer_id
        if external_reference is not UNSET:
            field_dict["externalReference"] = external_reference
        if currency is not UNSET:
            field_dict["currency"] = currency
        if customer is not UNSET:
            field_dict["customer"] = customer
        if buyer_points is not UNSET:
            field_dict["buyerPoints"] = buyer_points
        if notes is not UNSET:
            field_dict["notes"] = notes

        return field_dict

    @classmethod
    def from_dict(cls, src_dict: Mapping[str, Any]) -> Self:
        from ..models.customer import Customer
        from ..models.line import Line
        from ..models.payment import Payment
        from ..models.pos_register import PosRegister

        d = dict(src_dict)
        register = PosRegister.from_dict(d.pop("register"))

        payment = Payment.from_dict(d.pop("payment"))

        lines = []
        _lines = d.pop("lines")
        for lines_item_data in _lines:
            lines_item = Line.from_dict(lines_item_data)

            lines.append(lines_item)

        _issuer_id = d.pop("issuerId", UNSET)
        issuer_id: UUID | Unset
        if isinstance(_issuer_id, Unset):
            issuer_id = UNSET
        else:
            issuer_id = UUID(_issuer_id)

        external_reference = d.pop("externalReference", UNSET)

        currency = d.pop("currency", UNSET)

        _customer = d.pop("customer", UNSET)
        customer: Customer | Unset
        if isinstance(_customer, Unset):
            customer = UNSET
        else:
            customer = Customer.from_dict(_customer)

        buyer_points = d.pop("buyerPoints", UNSET)

        notes = cast(list[str], d.pop("notes", UNSET))

        pos_ticket_request = cls(
            register=register,
            payment=payment,
            lines=lines,
            issuer_id=issuer_id,
            external_reference=external_reference,
            currency=currency,
            customer=customer,
            buyer_points=buyer_points,
            notes=notes,
        )

        pos_ticket_request.additional_properties = d
        return pos_ticket_request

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
