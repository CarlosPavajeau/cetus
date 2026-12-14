from enum import StrEnum


class DeliveryStatus(StrEnum):
    BOUNCED = "BOUNCED"
    COMPLAINED = "COMPLAINED"
    DELIVERED = "DELIVERED"
    FAILED = "FAILED"
    PENDING = "PENDING"
    SENT = "SENT"
    SKIPPED = "SKIPPED"

    def __str__(self) -> str:
        return str(self.value)
