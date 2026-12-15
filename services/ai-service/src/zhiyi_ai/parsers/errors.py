from __future__ import annotations


class DocumentParseError(ValueError):
    """可向用户展示的安全解析错误，不包含原文或底层堆栈。"""

    def __init__(self, code: str, message: str) -> None:
        super().__init__(message)
        self.code = code
        self.message = message
