from __future__ import annotations

from dataclasses import dataclass, field
from typing import Literal


@dataclass(frozen=True, slots=True)
class FileDescriptor:
    file_id: str
    original_name: str
    content_type: str
    size_bytes: int
    sha256: str

    @classmethod
    def from_dict(cls, value: dict) -> "FileDescriptor":
        return cls(
            file_id=str(value.get("fileId") or value.get("file_id") or ""),
            original_name=str(value.get("originalName") or value.get("name") or "attachment"),
            content_type=str(value.get("contentType") or "application/octet-stream").lower(),
            size_bytes=int(value.get("sizeBytes") or 0),
            sha256=str(value.get("sha256") or "").lower(),
        )


@dataclass(frozen=True, slots=True)
class ParseWarning:
    code: str
    severity: Literal["INFO", "REVIEW_REQUIRED", "BLOCKING"]
    message: str
    source_ref: str | None = None

    def to_dict(self) -> dict:
        return {"code": self.code, "severity": self.severity,
                "message": self.message, "sourceRef": self.source_ref}


@dataclass(frozen=True, slots=True)
class PageExtraction:
    page: int | None
    method: Literal["TEXT_LAYER", "OCR", "PLAIN"]
    char_count: int
    confidence: float | None = None


@dataclass(frozen=True, slots=True)
class SourceReference:
    file_id: str
    sha256: str
    method: str
    status: Literal["COMPLETE", "INCOMPLETE"]
    char_count: int
    pages: tuple[PageExtraction, ...] = ()

    def to_dict(self) -> dict:
        return {
            "fileId": self.file_id,
            "sha256": self.sha256,
            "method": self.method,
            "status": self.status,
            "charCount": self.char_count,
            "pages": [{"page": page.page, "method": page.method,
                       "charCount": page.char_count, "confidence": page.confidence}
                      for page in self.pages],
        }


@dataclass(slots=True)
class ParsedDocument:
    descriptor: FileDescriptor
    text: str = ""
    pages: tuple[PageExtraction, ...] = ()
    warnings: list[ParseWarning] = field(default_factory=list)
    failure_status: Literal["NEEDS_INPUT", "FAILED"] | None = None

    @property
    def complete(self) -> bool:
        return self.failure_status is None and not any(
            warning.severity == "BLOCKING" for warning in self.warnings)

    @property
    def source_reference(self) -> SourceReference:
        methods = sorted({page.method for page in self.pages})
        method = methods[0] if len(methods) == 1 else ("MIXED" if methods else "UNREADABLE")
        return SourceReference(
            file_id=self.descriptor.file_id,
            sha256=self.descriptor.sha256,
            method=method,
            status="COMPLETE" if self.complete else "INCOMPLETE",
            char_count=sum(page.char_count for page in self.pages),
            pages=self.pages,
        )
