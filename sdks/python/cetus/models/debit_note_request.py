from __future__ import annotations

from collections.abc import Mapping
from typing import TYPE_CHECKING, Any, Self, TypeVar, cast
from uuid import UUID

from attrs import define as _attrs_define
from attrs import field as _attrs_field

from ..models.debit_note_concept import DebitNoteConcept
from ..types import UNSET, Unset

if TYPE_CHECKING:
    from ..models.line import Line


T = TypeVar("T", bound="DebitNoteRequest")


@_attrs_define
class DebitNoteRequest:
    """
    Attributes:
        invoice_id (UUID):
        concept (DebitNoteConcept): Concepto de la nota débito (tabla 13.2.5 del anexo).

            - `INTEREST`: Intereses (1).
            - `EXPENSES`: Gastos por cobrar (2).
            - `VALUE_CHANGE`: Cambio del valor (3).
            - `OTHER`: Otros (4).
        description (str): Motivo de la nota; aparece en el documento.
        lines (list[Line]): Lo que la nota cobra, de 1 a 500 líneas.
        external_reference (str | Unset): Tu referencia. Vuelve en las respuestas y los webhooks.
        notes (list[str] | Unset): Notas libres que aparecen en el documento.
    """

    invoice_id: UUID
    concept: DebitNoteConcept
    description: str
    lines: list[Line]
    external_reference: str | Unset = UNSET
    notes: list[str] | Unset = UNSET
    additional_properties: dict[str, Any] = _attrs_field(init=False, factory=dict)

    def to_dict(self) -> dict[str, Any]:
        invoice_id = str(self.invoice_id)

        concept = self.concept.value

        description = self.description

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
                "lines": lines,
            }
        )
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

        concept = DebitNoteConcept(d.pop("concept"))

        description = d.pop("description")

        lines = []
        _lines = d.pop("lines")
        for lines_item_data in _lines:
            lines_item = Line.from_dict(lines_item_data)

            lines.append(lines_item)

        external_reference = d.pop("externalReference", UNSET)

        notes = cast(list[str], d.pop("notes", UNSET))

        debit_note_request = cls(
            invoice_id=invoice_id,
            concept=concept,
            description=description,
            lines=lines,
            external_reference=external_reference,
            notes=notes,
        )

        debit_note_request.additional_properties = d
        return debit_note_request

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
