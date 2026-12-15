from __future__ import annotations

from dataclasses import dataclass


@dataclass(frozen=True, slots=True)
class OcrLine:
    text: str
    score: float | None
    box: list[list[float]] | None = None


@dataclass(frozen=True, slots=True)
class OcrPage:
    source_ref: str
    lines: tuple[OcrLine, ...]

    @property
    def text(self) -> str:
        return "\n".join(line.text for line in self.lines if line.text)


class OcrWorkerError(RuntimeError):
    def __init__(self, code: str, message: str, *, retryable: bool = True) -> None:
        super().__init__(message)
        self.code = code
        self.message = message
        self.retryable = retryable
