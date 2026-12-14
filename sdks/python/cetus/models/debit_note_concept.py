from enum import StrEnum


class DebitNoteConcept(StrEnum):
    EXPENSES = "EXPENSES"
    INTEREST = "INTEREST"
    OTHER = "OTHER"
    VALUE_CHANGE = "VALUE_CHANGE"

    def __str__(self) -> str:
        return str(self.value)
