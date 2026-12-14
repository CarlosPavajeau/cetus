from enum import StrEnum


class TaxType(StrEnum):
    ICA = "ICA"
    INC = "INC"
    IVA = "IVA"

    def __str__(self) -> str:
        return str(self.value)
