from enum import StrEnum


class CreditNoteConcept(StrEnum):
    CANCELLATION = "CANCELLATION"
    EARLY_PAYMENT_DISCOUNT = "EARLY_PAYMENT_DISCOUNT"
    PARTIAL_RETURN = "PARTIAL_RETURN"
    PRICE_ADJUSTMENT = "PRICE_ADJUSTMENT"
    REBATE = "REBATE"
    VOLUME_DISCOUNT = "VOLUME_DISCOUNT"

    def __str__(self) -> str:
        return str(self.value)
