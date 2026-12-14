from enum import StrEnum


class IdentificationType(StrEnum):
    CITIZEN_ID = "CITIZEN_ID"
    CIVIL_REGISTRY = "CIVIL_REGISTRY"
    FOREIGNER_CARD = "FOREIGNER_CARD"
    FOREIGNER_ID = "FOREIGNER_ID"
    FOREIGN_DOCUMENT = "FOREIGN_DOCUMENT"
    FOREIGN_NIT = "FOREIGN_NIT"
    IDENTITY_CARD = "IDENTITY_CARD"
    NIT = "NIT"
    NUIP = "NUIP"
    PASSPORT = "PASSPORT"
    PEP = "PEP"

    def __str__(self) -> str:
        return str(self.value)
