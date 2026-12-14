from enum import StrEnum


class PaymentMethod(StrEnum):
    CASH = "CASH"
    CREDIT = "CREDIT"

    def __str__(self) -> str:
        return str(self.value)
