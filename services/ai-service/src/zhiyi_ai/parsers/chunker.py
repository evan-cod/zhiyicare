"""文本分块。

按标题层级与段落切分：先按 Markdown 标题分段，再对过长段落按句子切，
保留 section 供引用定位。不按固定字数硬切，避免把一条操作步骤截断成两条。
"""

from __future__ import annotations

import re
from dataclasses import dataclass

MAX_CHARS = 700
MAX_HEADER_CHARS = 200


@dataclass
class Chunk:
    chunk_index: int
    section: str
    text: str


_HEADING = re.compile(r"^(#{1,4})\s+(.*)$")
_SENTENCE = re.compile(r"(?<=[。！？；\n])")


def normalize(raw: str) -> str:
    text = raw.replace("\r\n", "\n").replace("\r", "\n")
    text = re.sub(r"[ \t]+\n", "\n", text)
    text = re.sub(r"\n{3,}", "\n\n", text)
    return text.strip()


def split_blocks(text: str) -> list[tuple[str, str]]:
    """返回 (section, 段落文本) 列表。标题本身不进入正文，只作为来源定位。"""
    blocks: list[tuple[str, str]] = []
    section = ""
    buffer: list[str] = []

    def flush() -> None:
        if buffer:
            body = "\n".join(buffer).strip()
            if body:
                blocks.append((section, body))
            buffer.clear()

    for line in text.split("\n"):
        match = _HEADING.match(line.strip())
        if match:
            flush()
            section = match.group(2).strip()
        elif line.strip():
            buffer.append(line.strip())
    flush()
    return blocks


def _split_long(section: str, body: str) -> list[tuple[str, str]]:
    if len(body) <= MAX_CHARS:
        return [(section, body)]
    pieces: list[tuple[str, str]] = []
    current = ""
    for sentence in _SENTENCE.split(body):
        if not sentence:
            continue
        if current and len(current) + len(sentence) > MAX_CHARS:
            pieces.append((section, current.strip()))
            current = ""
        while len(sentence) > MAX_CHARS:
            pieces.append((section, sentence[:MAX_CHARS].strip()))
            sentence = sentence[MAX_CHARS:]
        current += sentence
    if current.strip():
        pieces.append((section, current.strip()))
    return pieces


def chunk(text: str) -> list[Chunk]:
    blocks = split_blocks(normalize(text))
    expanded: list[tuple[str, str]] = []
    for section, body in blocks:
        expanded.extend(_split_long(section, body))
    chunks: list[Chunk] = []
    for index, (section, body) in enumerate(expanded):
        if not body.strip():
            continue
        header = f"【{section[:MAX_HEADER_CHARS]}】\n" if section else ""
        chunks.append(Chunk(chunk_index=index, section=section, text=header + body))
    return chunks
