from enum import StrEnum


class IssuerStatus(StrEnum):
    ENABLED = "ENABLED"
    ONBOARDING = "ONBOARDING"
    TESTING = "TESTING"

    def __str__(self) -> str:
        return str(self.value)
