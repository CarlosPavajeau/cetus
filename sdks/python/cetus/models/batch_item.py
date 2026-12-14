from __future__ import annotations

from collections.abc import Mapping
from typing import TYPE_CHECKING, Any, Self, TypeVar, cast

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..types import UNSET, Unset

if TYPE_CHECKING:
    from ..models.batch_customer import BatchCustomer
    from ..models.batch_line import BatchLine
    from ..models.payment import Payment


T = TypeVar("T", bound="BatchItem")


@_attrs_define
class BatchItem:
    """Una factura del lote.

    Attributes:
        reference (str): Tu referencia de la factura, única en el lote.
        customer (BatchCustomer): El adquiriente. Si su identificación está en el catálogo de clientes, los campos
            vacíos se toman de allí.
        payment (Payment): Cómo se paga la factura.
        lines (list[BatchLine]): Lo que se factura, de 1 a 500 líneas.
        currency (str | Unset): Moneda ISO 4217. Por ahora solo `COP`, el valor por defecto.
        notes (list[str] | Unset): Notas libres que aparecen en el documento.
    """

    reference: str
    customer: BatchCustomer
    payment: Payment
    lines: list[BatchLine]
    currency: str | Unset = UNSET
    notes: list[str] | Unset = UNSET
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)

    def to_dict(self) -> dict[str, Any]:
        reference = self.reference

        customer = self.customer.to_dict()

        payment = self.payment.to_dict()

        lines = []
        for lines_item_data in self.lines:
            lines_item = lines_item_data.to_dict()
            lines.append(lines_item)

        currency = self.currency

        notes: list[str] | Unset = UNSET
        if not isinstance(self.notes, Unset):
            notes = self.notes

        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update(
            {
                "reference": reference,
                "customer": customer,
                "payment": payment,
                "lines": lines,
            }
        )
        if currency is not UNSET:
            field_dict["currency"] = currency
        if notes is not UNSET:
            field_dict["notes"] = notes

        return field_dict

    @classmethod
    def from_dict(cls, src_dict: Mapping[str, Any]) -> Self:
        from ..models.batch_customer import BatchCustomer
        from ..models.batch_line import BatchLine
        from ..models.payment import Payment

        d = dict(src_dict)
        reference = d.pop("reference")

        customer = BatchCustomer.from_dict(d.pop("customer"))

        payment = Payment.from_dict(d.pop("payment"))

        lines = []
        _lines = d.pop("lines")
        for lines_item_data in _lines:
            lines_item = BatchLine.from_dict(lines_item_data)

            lines.append(lines_item)

        currency = d.pop("currency", UNSET)

        notes = cast(list[str], d.pop("notes", UNSET))

        batch_item = cls(
            reference=reference,
            customer=customer,
            payment=payment,
            lines=lines,
            currency=currency,
            notes=notes,
        )

        batch_item.additional_properties = d
        return batch_item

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
