from enum import StrEnum


class BatchStatus(StrEnum):
    COMPLETED = "COMPLETED"
    EXPANDING = "EXPANDING"
    FAILED = "FAILED"
    PARTIAL = "PARTIAL"
    PROCESSING = "PROCESSING"
    RECEIVED = "RECEIVED"

    def __str__(self) -> str:
        return str(self.value)
