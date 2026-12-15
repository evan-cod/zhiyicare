from __future__ import annotations

import json
import unittest
from types import SimpleNamespace

from zhiyi_ai.core.settings import Settings
from zhiyi_ai.graphs.report.analyze import analyze_context
from zhiyi_ai.infrastructure.llm.chat_client import CompletionResult, LlmUnavailable


class FakeChat:
    def __init__(self, payload, finish_reason="stop", error=None):
        self.payload = payload
        self.finish_reason = finish_reason
        self.error = error
        self.messages = []

    async def complete_detailed(self, messages, **kwargs):
        self.messages = messages
        if self.error:
            raise self.error
        text = self.payload if isinstance(self.payload, str) else json.dumps(self.payload, ensure_ascii=False)
        return CompletionResult(text=text, finish_reason=self.finish_reason)


class ReportAnalysisQualityTest(unittest.IsolatedAsyncioTestCase):
    def _container(self, payload, finish_reason="stop", error=None):
        chat = FakeChat(payload, finish_reason, error)
        return SimpleNamespace(chat=chat, settings=Settings()), chat

    async def test_valid_result_preserves_original_values(self):
        payload = {
            "summary": "血压读数偏高，请人工复核。",
            "abnormalItems": [{"name": "血压", "rawValue": "120/80", "unit": "mmHg",
                               "referenceText": "80-129", "note": "合成样例"}],
            "needsInput": [],
            "confidence": 0.99,
        }
        container, _ = self._container(payload)

        result = await analyze_context(container, "血压 120/80 mmHg，参考 80-129 mmHg")

        self.assertEqual("SUCCEEDED", result["status"])
        self.assertEqual("120/80", result["abnormalItems"][0]["rawValue"])
        self.assertIsNone(result["confidence"])

    async def test_long_input_is_not_silently_truncated(self):
        container, chat = self._container({"summary": "ok", "abnormalItems": [], "needsInput": []})
        long_text = "血压 120/80 mmHg\n" + "x" * 7000

        result = await analyze_context(container, long_text)

        self.assertEqual("SUCCEEDED", result["status"])
        self.assertIn("x" * 7000, chat.messages[-1].content)

    async def test_wrong_result_shape_is_failed(self):
        container, _ = self._container({"summary": "bad", "abnormalItems": {}, "needsInput": []})
        result = await analyze_context(container, "可读内容")
        self.assertEqual("FAILED", result["status"])
        self.assertEqual("MODEL_OUTPUT_INVALID", result["warnings"][0]["code"])

    async def test_invented_raw_value_is_rejected(self):
        payload = {"summary": "bad", "abnormalItems": [{"name": "血糖", "rawValue": "999", "unit": "mmol/L"}],
                   "needsInput": []}
        container, _ = self._container(payload)
        result = await analyze_context(container, "血糖 5.6 mmol/L")
        self.assertEqual("FAILED", result["status"])
        self.assertEqual("RESULT_SOURCE_MISMATCH", result["warnings"][0]["code"])

    async def test_invalid_json_and_length_are_failed(self):
        for payload, finish in [("not-json", "stop"), ("{}", "length")]:
            container, _ = self._container(payload, finish)
            result = await analyze_context(container, "可读内容")
            self.assertEqual("FAILED", result["status"])

    async def test_model_unavailable_remains_typed_error(self):
        container, _ = self._container("", error=LlmUnavailable("synthetic outage"))
        with self.assertRaises(LlmUnavailable):
            await analyze_context(container, "可读内容")


if __name__ == "__main__":
    unittest.main()
