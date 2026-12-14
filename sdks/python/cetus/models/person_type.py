from enum import StrEnum


class PersonType(StrEnum):
    LEGAL_ENTITY = "LEGAL_ENTITY"
    NATURAL_PERSON = "NATURAL_PERSON"

    def __str__(self) -> str:
        return str(self.value)
