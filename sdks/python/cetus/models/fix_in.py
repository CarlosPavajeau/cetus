from enum import StrEnum


class FixIn(StrEnum):
    CUSTOMER = "CUSTOMER"
    ISSUER = "ISSUER"
    NUMBERING = "NUMBERING"

    def __str__(self) -> str:
        return str(self.value)
