"""SSE 编码格式的单元测试。"""

from zhiyi_ai.application.chat_service import encode_sse


def test_encode_sse_format():
    frame = encode_sse({"event": "delta", "data": {"text": "你好"}})
    assert frame == 'event: delta\ndata: {"text": "你好"}\n\n'


def test_encode_sse_keeps_chinese_unescaped():
    frame = encode_sse({"event": "stage", "data": {"label": "正在检索护理规范"}})
    assert "正在检索护理规范" in frame
    assert "\\u" not in frame
