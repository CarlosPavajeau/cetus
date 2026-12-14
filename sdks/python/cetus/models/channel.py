from enum import StrEnum


class Channel(StrEnum):
    EMAIL = "EMAIL"

    def __str__(self) -> str:
        return str(self.value)
