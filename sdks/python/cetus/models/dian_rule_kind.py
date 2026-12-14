from enum import StrEnum


class DianRuleKind(StrEnum):
    NOTIFICATION = "NOTIFICATION"
    REJECTION = "REJECTION"

    def __str__(self) -> str:
        return str(self.value)
