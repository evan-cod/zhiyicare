"""体检报告分析。

只做信息整理，不下诊断、不给处方。
输出结构固定：摘要、异常项（保留原值与单位）、需要人工确认项。
"""

from __future__ import annotations

import json
import logging
import re

from zhiyi_ai.application.dependencies import Container
from zhiyi_ai.infrastructure.llm.chat_client import ChatMessage, LlmUnavailable

logger = logging.getLogger(__name__)

REPORT_PROMPT = """你是护理机构的报告整理助手。阅读提供的体检资料，整理成护理人员可核对的信息。

严格约束：
1. 不得下诊断、不得建议用药或剂量；只做"信息整理"。
2. 保留原值、单位与参考区间原文；原文没有单位就留空，不要推测。
3. needsInput 只用于"AI 无法读取到内容"的情况：文件损坏、扫描件模糊、关键数值缺失导致无法整理。
   资料齐全但缺少参考区间、缺少既往史等，属于正常的报告不完整，写入对应条目的 note，不放进 needsInput。
4. 只要能从已有资料整理出内容，就把 needsInput 留空，输出有效整理结果。
5. 只输出 JSON，结构如下：
{
  "summary": "一段话概括本次报告看到的主要情况",
  "abnormalItems": [{"name": "指标名", "rawValue": "原值", "unit": "单位或空", "referenceText": "参考区间或空", "note": "简短说明"}],
  "needsInput": ["需要补充或重新提供的具体内容"],
  "confidence": 0.0
}
报告资料：
"""


async def analyze(container: Container, manual_text: str, metrics: list[dict]) -> dict:
    context = []
    if manual_text.strip():
        context.append("【用户提供的文字】\n" + manual_text.strip()[:6000])
    if metrics:
        context.append("【用户录入的指标】\n" + json.dumps(metrics, ensure_ascii=False))
    if not context:
        return {
            "summary": "",
            "abnormalItems": [],
            "needsInput": ["没有可分析的报告内容，请上传报告或填写指标"],
            "confidence": 0.0,
            "status": "NEEDS_INPUT",
        }

    try:
        raw = await container.chat.complete(
            [ChatMessage("system", "你只输出 JSON。"),
             ChatMessage("user", REPORT_PROMPT + "\n\n".join(context))],
            temperature=0.0, max_tokens=1500,
        )
    except LlmUnavailable as exc:
        raise RuntimeError(f"模型不可用: {exc}") from exc

    payload = _parse_json(raw)
    if payload is None:
        # 模型没给合法 JSON 时不编造结果，标记为需要补充
        return {
            "summary": "",
            "abnormalItems": [],
            "needsInput": ["报告内容未能被可靠解析，请补充更清晰的报告或手工录入关键指标"],
            "confidence": 0.0,
            "status": "NEEDS_INPUT",
        }
    payload.setdefault("summary", "")
    payload.setdefault("abnormalItems", [])
    payload.setdefault("needsInput", [])
    payload["status"] = "NEEDS_INPUT" if payload.get("needsInput") else "SUCCEEDED"
    return payload


def _parse_json(text: str) -> dict | None:
    match = re.search(r"\{.*\}", text, re.S)
    if not match:
        return None
    try:
        data = json.loads(match.group(0))
        return data if isinstance(data, dict) else None
    except json.JSONDecodeError:
        return None
