"""体检报告信息整理；只保留可由本次输入回指的内容，不下诊断。"""

from __future__ import annotations

import json
import re

from pydantic import BaseModel, ConfigDict, Field, ValidationError

from zhiyi_ai.application.dependencies import Container
from zhiyi_ai.infrastructure.llm.chat_client import ChatMessage

REPORT_PROMPT = """你是护理机构的报告整理助手。阅读提供的体检资料，整理成护理人员可核对的信息。

严格约束：
1. 不得下诊断、不得建议用药或剂量；只做信息整理。
2. 保留原值、单位与参考区间原文；原文没有单位就留空，不要推测或补全。
3. needsInput 只用于现有文字无法可靠整理的情况。缺少参考区间、既往史不等于读不出内容，写入对应条目的 note。
4. 异常项的 rawValue、unit、referenceText 必须逐字来自资料，不得生成资料中不存在的指标或数值。
5. 只输出 JSON：
{"summary":"主要情况摘要","abnormalItems":[{"name":"指标名","rawValue":"原值","unit":"单位或空","referenceText":"参考区间或空","note":"简短说明"}],"needsInput":[]}
报告资料：
"""


class AbnormalItemModel(BaseModel):
    model_config = ConfigDict(extra="ignore")

    name: str = Field(min_length=1, max_length=200)
    rawValue: str = Field(min_length=1, max_length=500)
    unit: str | None = Field(default=None, max_length=100)
    referenceText: str | None = Field(default=None, max_length=500)
    note: str | None = Field(default=None, max_length=1000)


class ReportAnalysisModel(BaseModel):
    model_config = ConfigDict(extra="ignore")

    summary: str = Field(default="", max_length=5000)
    abnormalItems: list[AbnormalItemModel] = Field(default_factory=list, max_length=100)
    needsInput: list[str] = Field(default_factory=list, max_length=50)


async def analyze_context(container: Container, context: str) -> dict:
    if not context.strip():
        return _failure(container, "NEEDS_INPUT", "REPORT_INPUT_EMPTY", "没有可分析的报告内容")

    messages = [ChatMessage("system", "你只输出 JSON。"),
                ChatMessage("user", REPORT_PROMPT + context)]
    completion = await container.chat.complete_detailed(messages, temperature=0.0, max_tokens=1500)
    if completion.finish_reason == "length":
        return _failure(container, "FAILED", "MODEL_OUTPUT_TRUNCATED", "模型输出被截断，请重试分析")

    payload = _parse_json(completion.text)
    if payload is None:
        return _failure(container, "FAILED", "MODEL_OUTPUT_INVALID", "模型未返回可靠的 JSON 结果")
    try:
        parsed = ReportAnalysisModel.model_validate(payload)
    except ValidationError:
        return _failure(container, "FAILED", "MODEL_OUTPUT_INVALID", "模型返回的结果结构不符合契约")

    if any(not _source_backed(item, context) for item in parsed.abnormalItems):
        return _failure(container, "FAILED", "RESULT_SOURCE_MISMATCH", "模型生成了无法回指原始资料的指标内容")

    result = parsed.model_dump()
    result["confidence"] = None
    result["status"] = "NEEDS_INPUT" if parsed.needsInput else "SUCCEEDED"
    result["warnings"] = []
    if parsed.needsInput:
        result["warnings"].append({
            "code": "MODEL_REQUESTED_INPUT", "severity": "BLOCKING",
            "message": "模型无法可靠整理现有文字，请补充清晰内容", "sourceRef": None,
        })
    result["sourceReferences"] = []
    result["modelMetadata"] = _metadata(container)
    return result


def _source_backed(item: AbnormalItemModel, context: str) -> bool:
    normalized = _normalize(context)
    values = [item.rawValue]
    if item.unit:
        values.append(item.unit)
    if item.referenceText:
        values.append(item.referenceText)
    return all(_normalize(value) in normalized for value in values)


def _normalize(text: str) -> str:
    return " ".join(text.split())


def _failure(container: Container, status: str, code: str, message: str) -> dict:
    return {
        "summary": "",
        "abnormalItems": [],
        "needsInput": [message] if status == "NEEDS_INPUT" else [],
        "confidence": None,
        "status": status,
        "warnings": [{"code": code, "severity": "BLOCKING", "message": message, "sourceRef": None}],
        "sourceReferences": [],
        "modelMetadata": _metadata(container),
    }


def _metadata(container: Container) -> dict:
    return {"model": container.settings.llm_model, "promptVersion": "report-v2", "parserVersion": "document-v1"}


def _parse_json(text: str) -> dict | None:
    match = re.search(r"\{.*\}", text, re.S)
    if not match:
        return None
    try:
        data = json.loads(match.group(0))
        return data if isinstance(data, dict) else None
    except json.JSONDecodeError:
        return None
