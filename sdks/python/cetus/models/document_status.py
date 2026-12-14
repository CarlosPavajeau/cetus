from enum import StrEnum


class DocumentStatus(StrEnum):
    ACCEPTED = "ACCEPTED"
    FAILED = "FAILED"
    PROCESSING = "PROCESSING"
    RECEIVED = "RECEIVED"
    REJECTED = "REJECTED"
    SUBMITTED = "SUBMITTED"

    def __str__(self) -> str:
        return str(self.value)
