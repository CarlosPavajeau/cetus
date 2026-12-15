from enum import StrEnum


class ValidationSeverity(StrEnum):
    ERROR = "ERROR"
    WARNING = "WARNING"

    def __str__(self) -> str:
        return str(self.value)
