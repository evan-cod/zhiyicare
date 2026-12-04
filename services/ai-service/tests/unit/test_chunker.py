"""分块与意图归一化的单元测试。不依赖网络与数据库。"""

from zhiyi_ai.graphs.chat.nodes import _normalize_intent
from zhiyi_ai.parsers.chunker import MAX_CHARS, chunk, normalize, split_blocks


def test_split_blocks_respects_headings():
    text = "# 标题\n\n## 第一节\n内容一。\n\n## 第二节\n内容二。"
    blocks = split_blocks(normalize(text))
    # 只有标题没有正文的节不产生空块
    assert [s for s, _ in blocks] == ["第一节", "第二节"]
    assert blocks[0][1] == "内容一。"


def test_long_paragraph_is_split_by_sentence():
    sentence = "这是一句用于测试分块的护理操作说明。"
    long_text = "## 长节\n" + sentence * 40
    chunks = chunk(long_text)
    assert len(chunks) > 1
    assert all(len(c.text) <= 760 for c in chunks)
    # 每个片段的 section 都保留，便于引用定位
    assert all(c.section == "长节" for c in chunks)


def test_long_plain_text_line_is_bounded_even_without_sentence_delimiters():
    text = "流程记录" * 1000
    chunks = chunk(text)
    assert all(len(item.text) <= MAX_CHARS for item in chunks)
    assert "".join(item.text for item in chunks) == text


def test_chunk_text_includes_section_header():
    chunks = chunk("## 操作步骤\n#1 先洗手。\n#2 再协助老人。")
    assert len(chunks) == 1
    assert chunks[0].text.startswith("【操作步骤】")


def test_empty_text_yields_no_chunks():
    assert chunk("   \n\n  ") == []


def test_normalize_collapses_blank_lines():
    assert normalize("a\r\n\r\n\r\n\r\nb") == "a\n\nb"


class TestIntentNormalize:
    def test_exact_token(self):
        assert _normalize_intent("business", "随便问") == "business"

    def test_token_with_explanation(self):
        assert _normalize_intent("这是 business 类型", "随便问") == "business"

    def test_fallback_to_business_for_counting_questions(self):
        assert _normalize_intent("我不知道", "今天还有多少护理任务没完成？") == "business"

    def test_fallback_to_knowledge_by_default(self):
        assert _normalize_intent("我不知道", "噎食怎么处理") == "knowledge"

    def test_unsupported_is_recognized(self):
        assert _normalize_intent("unsupported", "今天天气如何") == "unsupported"
