from enum import StrEnum


class Environment(StrEnum):
    LIVE = "LIVE"
    SANDBOX = "SANDBOX"
    TEST = "TEST"

    def __str__(self) -> str:
        return str(self.value)
