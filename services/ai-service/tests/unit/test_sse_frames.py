"""SSE 编码格式的单元测试。"""

from zhiyi_ai.application.chat_service import _split_for_stream, encode_sse


def test_encode_sse_format():
    frame = encode_sse({"event": "delta", "data": {"text": "你好"}})
    assert frame == 'event: delta\ndata: {"text": "你好"}\n\n'


def test_encode_sse_keeps_chinese_unescaped():
    frame = encode_sse({"event": "stage", "data": {"label": "正在检索护理规范"}})
    assert "正在检索护理规范" in frame
    assert "\\u" not in frame


def test_split_for_stream_preserves_content():
    text = "这是一段用于测试流式分片的回答内容。" * 20
    pieces = _split_for_stream(text, size=24)
    assert "".join(pieces) == text
    assert all(len(p) <= 24 for p in pieces)


def test_split_for_stream_empty():
    assert _split_for_stream("") == []
