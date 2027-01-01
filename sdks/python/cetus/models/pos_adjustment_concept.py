from enum import StrEnum


class PosAdjustmentConcept(StrEnum):
    CANCELLATION = "CANCELLATION"
    OTHER = "OTHER"
    PARTIAL_RETURN = "PARTIAL_RETURN"
    PRICE_ADJUSTMENT = "PRICE_ADJUSTMENT"
    REBATE = "REBATE"

    def __str__(self) -> str:
        return str(self.value)
