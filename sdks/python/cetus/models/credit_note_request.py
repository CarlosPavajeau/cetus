from __future__ import annotations

from collections.abc import Mapping
from typing import TYPE_CHECKING, Any, Self, TypeVar, cast
from uuid import UUID

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..models.credit_note_concept import CreditNoteConcept
from ..types import UNSET, Unset

if TYPE_CHECKING:
    from ..models.line import Line


T = TypeVar("T", bound="CreditNoteRequest")


@_attrs_define
class CreditNoteRequest:
    """
    Attributes:
        invoice_id (UUID):
        concept (CreditNoteConcept): Concepto de la nota crédito (tabla 13.2.4 del anexo).

            - `PARTIAL_RETURN`: Devolución parcial de los bienes y/o no aceptación parcial del servicio (1).
            - `CANCELLATION`: Anulación de factura electrónica (2).
            - `REBATE`: Rebaja o descuento parcial o total (3).
            - `PRICE_ADJUSTMENT`: Ajuste de precio (4).
            - `EARLY_PAYMENT_DISCOUNT`: Descuento comercial por pronto pago (5).
            - `VOLUME_DISCOUNT`: Descuento comercial por volumen de ventas (6).
        description (str): Motivo de la nota; aparece en el documento.
        lines (list[Line] | Unset): Líneas que se acreditan. Una anulación (`CANCELLATION`) sin líneas acredita la
            factura completa.
        external_reference (str | Unset): Tu referencia. Vuelve en las respuestas y los webhooks.
        notes (list[str] | Unset): Notas libres que aparecen en el documento.
    """

    invoice_id: UUID
    concept: CreditNoteConcept
    description: str
    lines: list[Line] | Unset = UNSET
    external_reference: str | Unset = UNSET
    notes: list[str] | Unset = UNSET
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)

    def to_dict(self) -> dict[str, Any]:
        invoice_id = str(self.invoice_id)

        concept = self.concept.value

        description = self.description

        lines: list[dict[str, Any]] | Unset = UNSET
        if not isinstance(self.lines, Unset):
            lines = []
            for lines_item_data in self.lines:
                lines_item = lines_item_data.to_dict()
                lines.append(lines_item)

        external_reference = self.external_reference

        notes: list[str] | Unset = UNSET
        if not isinstance(self.notes, Unset):
            notes = self.notes

        field_dict: dict[str, Any] = {}
        field_dict.update(self.additional_properties)
        field_dict.update(
            {
                "invoiceId": invoice_id,
                "concept": concept,
                "description": description,
            }
        )
        if lines is not UNSET:
            field_dict["lines"] = lines
        if external_reference is not UNSET:
            field_dict["externalReference"] = external_reference
        if notes is not UNSET:
            field_dict["notes"] = notes

        return field_dict

    @classmethod
    def from_dict(cls, src_dict: Mapping[str, Any]) -> Self:
        from ..models.line import Line

        d = dict(src_dict)
        invoice_id = UUID(d.pop("invoiceId"))

        concept = CreditNoteConcept(d.pop("concept"))

        description = d.pop("description")

        _lines = d.pop("lines", UNSET)
        lines: list[Line] | Unset = UNSET
        if _lines is not UNSET:
            lines = []
            for lines_item_data in _lines:
                lines_item = Line.from_dict(lines_item_data)

                lines.append(lines_item)

        external_reference = d.pop("externalReference", UNSET)

        notes = cast(list[str], d.pop("notes", UNSET))

        credit_note_request = cls(
            invoice_id=invoice_id,
            concept=concept,
            description=description,
            lines=lines,
            external_reference=external_reference,
            notes=notes,
        )

        credit_note_request.additional_properties = d
        return credit_note_request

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
