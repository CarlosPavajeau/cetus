from enum import StrEnum


class CustomerViewTaxScheme(StrEnum):
    IVA = "IVA"
    NOT_APPLICABLE = "NOT_APPLICABLE"

    def __str__(self) -> str:
        return str(self.value)
