"""源文件文本提取。只处理纯文本类；PDF/图片需要 OCR，当前明确返回不支持信息。"""

from __future__ import annotations

SUPPORTED_TEXT = (".txt", ".md", ".csv")


def extract_text(content: bytes, filename: str = "") -> str:
    for encoding in ("utf-8", "gb18030"):
        try:
            return content.decode(encoding)
        except UnicodeDecodeError:
            continue
    raise ValueError(f"无法按 UTF-8/GB18030 解码：{filename}")
