"""文档优先与通用知识回退；纯合成数据，不调用外部模型。"""
import asyncio
import unittest
from contextlib import aclosing
from types import SimpleNamespace
from unittest.mock import AsyncMock, patch

from zhiyi_ai.graphs.chat import nodes
from zhiyi_ai.graphs.chat.state import ChatState, Citation
from zhiyi_ai.application.chat_service import stream_answer
from zhiyi_ai.api.routes.chat import list_messages


class FakeChat:
    def __init__(self, answer="可先介绍日常作息安排。", intent="knowledge"):
        self.answer, self.intent, self.calls = answer, intent, []

    async def complete(self, *args, **kwargs):
        return self.intent

    async def stream(self, messages):
        self.calls.append(messages)
        yield SimpleNamespace(text=self.answer, finish_reason=getattr(self, "finish_reason", "stop"))


def container(answer="可先介绍日常作息安排。"):
    return SimpleNamespace(chat=FakeChat(answer),
                           java=SimpleNamespace(get=AsyncMock(return_value=[])),
                           embeddings=SimpleNamespace(embed=AsyncMock(return_value=[[0.1]])),
                           settings=SimpleNamespace(llm_model="synthetic-model"))


def citation(index=1):
    return Citation(index, f"合成护理文档{index}", 1, "日常护理", f"chunk-{index}", "先介绍作息安排。", 0.9)


class ChatSourceTests(unittest.IsolatedAsyncioTestCase):
    async def test_simple_social_questions_skip_model_and_retrieval(self):
        c = container()
        c.chat.complete = AsyncMock(return_value="unsupported")
        for question, expected in (
            ("你好！", "我是智颐护理助手"),
            ("谢谢你", "不客气"),
            ("你好，你是谁？", "我是智颐护理助手"),
            ("你好，你用的什么模型？", "synthetic-model"),
        ):
            state = await nodes.route_intent(ChatState(question=question), c)
            self.assertEqual(state.answer_source, "ASSISTANT")
            self.assertIn(expected, state.answer)
        c.chat.complete.assert_not_awaited()
        c.java.get.assert_not_awaited()

    async def test_greeting_with_a_business_question_keeps_business_intent(self):
        c = container()
        c.chat.complete = AsyncMock(return_value="business")
        state = await nodes.route_intent(ChatState(question="你好，今天有多少护理任务？"), c)
        self.assertEqual(state.intent, "business")
        c.chat.complete.assert_awaited_once()

    async def test_first_delta_arrives_before_model_completion_or_mongo_write(self):
        c = container()
        release = asyncio.Event()

        async def chunks(messages):
            yield SimpleNamespace(text="", reasoning_content="不应显示", finish_reason=None)
            yield SimpleNamespace(text="护理建议。[", finish_reason=None)
            await release.wait()
            yield SimpleNamespace(text="99] 第二段。", finish_reason="stop")

        c.chat.stream = chunks
        c.mongo = SimpleNamespace(
            messages=SimpleNamespace(insert_many=AsyncMock()),
            chat_requests=SimpleNamespace(update_one=AsyncMock()),
            conversations=SimpleNamespace(update_one=AsyncMock()))
        async with aclosing(stream_answer(c, "test", "req", 3, "如何沟通？", {}, [])) as events:
            while (event := await asyncio.wait_for(anext(events), 2))["event"] != "delta":
                pass
            self.assertEqual(event["data"], {"text": "护理建议。", "sequence": 1})
            c.mongo.messages.insert_many.assert_not_awaited()
            release.set()
            rest = [event async for event in events]
        self.assertEqual(rest[0]["data"], {"text": " 第二段。", "sequence": 2})
        self.assertEqual(rest[-1]["event"], "done")
        rows = c.mongo.messages.insert_many.await_args.args[0]
        self.assertEqual([row["content"] for row in rows], ["如何沟通？", "护理建议。 第二段。"])

    async def test_closing_a_live_stream_releases_the_request(self):
        c = container()
        c.mongo = SimpleNamespace(
            messages=SimpleNamespace(insert_many=AsyncMock()),
            chat_requests=SimpleNamespace(update_one=AsyncMock()),
            conversations=SimpleNamespace(update_one=AsyncMock()))
        async with aclosing(stream_answer(c, "test", "req", 3, "如何沟通？", {}, [])) as events:
            self.assertEqual((await anext(events))["event"], "accepted")
        update = c.mongo.chat_requests.update_one.await_args.args[1]
        self.assertEqual(update["$set"]["status"], "INTERRUPTED")
        c.mongo.conversations.update_one.assert_awaited_once()
        c.mongo.messages.insert_many.assert_not_awaited()

    async def test_empty_library_still_calls_model(self):
        c = container()
        state = ChatState(question="如何帮助老人适应新环境？", intent="knowledge")
        await nodes.retrieve_knowledge(state, c)
        await nodes.compose_answer(state, c)
        await nodes.validate_citations(state, c)
        self.assertEqual(state.retrieval_status, "EMPTY")
        self.assertEqual(state.answer_source, "GENERAL")
        self.assertTrue(state.answer)
        self.assertEqual(len(c.chat.calls), 1)
        self.assertFalse(state.refused)

    async def test_low_score_is_not_a_document_source(self):
        c = container()
        c.java.get.return_value = [{"documentId": 1, "versionNo": 1}]
        chunk = SimpleNamespace(score=0.1)
        with patch.object(nodes, '_query_vectors', AsyncMock(return_value=[chunk])):
            state = await nodes.retrieve_knowledge(ChatState(question="作息"), c)
        self.assertEqual(state.retrieval_status, "EMPTY")
        self.assertEqual(state.retrieved, [])

    async def test_retrieval_outage_is_not_reported_as_no_match(self):
        c = container()
        c.java.get.side_effect = RuntimeError("synthetic outage")
        state = ChatState(question="日常沟通技巧", intent="knowledge")
        await nodes.retrieve_knowledge(state, c)
        await nodes.compose_answer(state, c)
        self.assertEqual(state.retrieval_status, "UNAVAILABLE")
        self.assertEqual(state.answer_source, "GENERAL")
        self.assertTrue(state.warnings)
        self.assertEqual(state.retrieved, [])

    async def test_document_number_is_preserved_and_invalid_removed(self):
        state = ChatState(answer="介绍作息。[2] 多交流。[98]", retrieved=[citation(1), citation(2)])
        await nodes.validate_citations(state, container())
        self.assertEqual(state.citations, [state.retrieved[1]])
        self.assertIn('[2]', state.answer)
        self.assertNotIn('[98]', state.answer)
        self.assertEqual(state.answer_source, 'DOCUMENT')

    async def test_general_answer_cannot_fabricate_citation(self):
        state = ChatState(answer="可以交流。[1]", retrieval_status="EMPTY")
        await nodes.validate_citations(state, container())
        self.assertEqual(state.answer, "可以交流。")
        self.assertEqual(state.citations, [])
        self.assertEqual(state.answer_source, "GENERAL")

    async def test_business_unavailable_does_not_ask_model_to_guess(self):
        c = container("共有 99 项任务。")
        state = ChatState(question="我的任务还有多少？", intent="business")
        await nodes.compose_answer(state, c)
        self.assertEqual(state.answer_source, "UNAVAILABLE")
        self.assertEqual(c.chat.calls, [])
        self.assertNotIn("99", state.answer)

    async def test_mixed_without_business_keeps_explicit_missing_context(self):
        c = container()
        state = ChatState(question="任务多少，如何安排沟通？", intent="mixed")
        await nodes.compose_answer(state, c)
        self.assertIn("未获取到授权业务数据", c.chat.calls[0][-1].content)

    async def test_retrieved_but_unused_is_not_labeled_document(self):
        state = ChatState(answer="通用知识说明。", retrieved=[citation()])
        await nodes.validate_citations(state, container())
        self.assertEqual(state.answer_source, "GENERAL")
        self.assertTrue(state.warnings)

    async def test_truncation_is_visible_not_silently_completed(self):
        c = container("尚未结束的回答")
        c.chat.finish_reason = "length"
        state = await nodes.compose_answer(ChatState(intent="knowledge"), c)
        self.assertEqual(state.finish_reason, "length")
        self.assertTrue(any("长度上限" in w for w in state.warnings))

    async def test_stream_persists_metadata_and_history_returns_it(self):
        c = container("介绍作息。[2] 通用知识补充：可以耐心交流。")
        saved = []
        async def insert(rows):
            saved.extend(rows)
        c.mongo = SimpleNamespace(
            messages=SimpleNamespace(insert_many=insert),
            chat_requests=SimpleNamespace(update_one=AsyncMock()),
            conversations=SimpleNamespace(update_one=AsyncMock(), find_one=AsyncMock(return_value={"ownerUserId": 3})))
        async def retrieve(state, container):
            state.retrieved = [citation(1), citation(2)]
            state.retrieval_status = "MATCHED"
            return state
        with patch.object(nodes, 'retrieve_knowledge', retrieve):
            events = [event async for event in stream_answer(c, "test", "req", 3, "如何沟通？", {"userId": 3}, [])]
        done = events[-1]
        self.assertEqual(done['event'], 'done')
        self.assertEqual(done['data']['answerSource'], 'DOCUMENT')
        self.assertEqual(saved[1]['retrievalStatus'], 'MATCHED')
        self.assertEqual(saved[1]['citations'][0]['sourceIndex'], 2)
        cursor = SimpleNamespace(to_list=AsyncMock(return_value=list(reversed(saved))))
        cursor.sort = lambda *args: cursor
        cursor.limit = lambda *args: cursor
        c.mongo.messages.find = lambda *args: cursor
        with patch('zhiyi_ai.api.routes.chat.get_container', return_value=c):
            history = await list_messages('test', 3)
        self.assertEqual(history['items'][0]['role'], 'user')
        self.assertEqual(history['items'][1]['answerSource'], 'DOCUMENT')
        self.assertEqual(history['items'][1]['citations'][0]['sourceIndex'], 2)
        self.assertEqual(history['items'][1]['warnings'], done['data']['warnings'])


if __name__ == '__main__':
    unittest.main()
