from enum import StrEnum


class FileFile(StrEnum):
    ATTACHED_DOCUMENT = "attached-document"
    PDF = "pdf"
    XML = "xml"

    def __str__(self) -> str:
        return str(self.value)
