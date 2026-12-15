"""报告持久恢复单测：全部使用 fake Mongo/Clock/分析器，不宣称真实 Mongo 或进程 kill 验收。"""

from __future__ import annotations

import asyncio
import copy
from datetime import datetime, timedelta, timezone
from types import SimpleNamespace

import pytest
from pymongo import ReturnDocument
from pymongo.errors import DuplicateKeyError

from zhiyi_ai.application.report_jobs import JobRequestConflict, ReportJobService
from zhiyi_ai.application.report_sources import ReportSourceService
from zhiyi_ai.callbacks.java_callbacks import report_event_id, report_result_digest, retry_pending
from zhiyi_ai.graphs.report.analyze import analyze_context
from zhiyi_ai.infrastructure.http.java_client import JavaRejected, JavaUnavailable
from zhiyi_ai.infrastructure.llm.chat_client import CompletionResult, LlmUnavailable
from zhiyi_ai.parsers.models import ParseWarning
from zhiyi_ai.parsers.ocr import OcrWorkerError

_MISSING = object()


def value(doc, field):
    return doc.get(field, _MISSING)


def compare(actual, expected):
    if isinstance(expected, dict) and "$exists" in expected:
        if (actual is not _MISSING) != bool(expected["$exists"]):
            return False
        if actual is _MISSING:
            return True
    if actual is _MISSING:
        return False
    if isinstance(expected, dict) and any(str(k).startswith("$") for k in expected):
        for op, operand in expected.items():
            if op == "$in" and actual not in operand:
                return False
            if op == "$lte" and not (actual is not None and actual <= operand):
                return False
            if op == "$lt" and not (actual is not None and actual < operand):
                return False
            if op == "$gte" and not (actual is not None and actual >= operand):
                return False
            if op == "$ne" and actual == operand:
                return False
            if op == "$exists" and ((actual is not _MISSING) != bool(operand)):
                return False
        return True
    return actual == expected


def matches(doc, query):
    for key, expected in (query or {}).items():
        if key == "$and":
            if not all(matches(doc, item) for item in expected):
                return False
        elif key == "$or":
            if not any(matches(doc, item) for item in expected):
                return False
        elif "$ne" in expected if isinstance(expected, dict) else False:
            # Mongo 的 $ne 对缺失字段也成立。
            if compare(value(doc, key), {k: v for k, v in expected.items() if k != "$ne"}):
                pass
            if value(doc, key) is not _MISSING and value(doc, key) == expected["$ne"]:
                return False
        elif not compare(value(doc, key), expected):
            return False
    return True


class UpdateResult:
    def __init__(self, modified_count):
        self.modified_count = modified_count


class FakeCollection:
    def __init__(self, name):
        self.name = name
        self.docs = []
        self.fail_next_update = False

    async def insert_one(self, doc):
        self._unique(doc)
        self.docs.append(copy.deepcopy(doc))
        return SimpleNamespace(inserted_id=doc.get("_id"))

    def _unique(self, doc):
        keys = []
        if self.name == "ai_jobs":
            keys = ["idempotencyKey", "jobId"]
        elif self.name == "callback_deliveries":
            keys = ["eventId"]
        for key in keys:
            if key in doc and any(row.get(key) == doc[key] for row in self.docs):
                raise DuplicateKeyError(f"duplicate {key}")
        if self.name == "report_results" and any(
                row.get("jobId") == doc.get("jobId")
                and row.get("resultVersion") == doc.get("resultVersion") for row in self.docs):
            raise DuplicateKeyError("duplicate result")

    async def find_one(self, query):
        return next((copy.deepcopy(row) for row in self.docs if matches(row, query)), None)

    def find(self, query):
        return FakeCursor([copy.deepcopy(row) for row in self.docs if matches(row, query)])

    @staticmethod
    def _apply(doc, update, inserting=False):
        for field, val in update.get("$setOnInsert", {}).items() if inserting else []:
            doc[field] = copy.deepcopy(val)
        for field, val in update.get("$set", {}).items():
            doc[field] = copy.deepcopy(val)
        for field, val in update.get("$inc", {}).items():
            doc[field] = int(doc.get(field, 0)) + val
        for field in update.get("$unset", {}):
            doc.pop(field, None)

    async def update_one(self, query, update, upsert=False):
        if self.fail_next_update:
            self.fail_next_update = False
            raise RuntimeError("synthetic projection failure")
        for row in self.docs:
            if matches(row, query):
                self._apply(row, update)
                return UpdateResult(1)
        if upsert:
            doc = {key: copy.deepcopy(val) for key, val in query.items()
                   if not key.startswith("$") and not isinstance(val, dict)}
            self._apply(doc, update, inserting=True)
            self._unique(doc)
            self.docs.append(doc)
        return UpdateResult(0)

    async def find_one_and_update(self, query, update, return_document=ReturnDocument.BEFORE):
        for row in self.docs:
            if matches(row, query):
                before = copy.deepcopy(row)
                self._apply(row, update)
                return before if return_document == ReturnDocument.BEFORE else copy.deepcopy(row)
        return None


class FakeCursor:
    def __init__(self, docs):
        self.docs = docs

    def limit(self, count):
        self.docs = self.docs[:count]
        return self

    async def to_list(self, length=None):
        return copy.deepcopy(self.docs if length is None else self.docs[:length])


class FakeMongo:
    def __init__(self):
        self.ai_jobs = FakeCollection("ai_jobs")
        self.report_results = FakeCollection("report_results")
        self.callback_deliveries = FakeCollection("callback_deliveries")


class MutableClock:
    def __init__(self):
        self.now = datetime(2026, 12, 5, tzinfo=timezone.utc)

    def __call__(self):
        return self.now

    def advance(self, seconds):
        self.now += timedelta(seconds=seconds)


class FakeJava:
    def __init__(self, error=None):
        self.error = error
        self.calls = []
        self.started = None
        self.release = None

    async def post(self, path, payload=None):
        self.calls.append((path, copy.deepcopy(payload)))
        if self.started is not None:
            self.started.set()
            await self.release.wait()
        if self.error:
            raise self.error
        return {"outcome": "APPLIED"}


class FakeReportSources:
    def __init__(self, results=None):
        self.results = results or []
        self.calls = []

    async def extract(self, **kwargs):
        self.calls.append(copy.deepcopy(kwargs))
        index = min(len(self.calls) - 1, len(self.results) - 1)
        result = self.results[index] if self.results else self.ready()
        if isinstance(result, Exception):
            raise result
        return copy.deepcopy(result)

    @staticmethod
    def ready():
        return SimpleNamespace(
            status="READY", context="血压 120/80 mmHg，仅为合成上下文",
            warnings=[ParseWarning(
                code="EXTRACTION_INFO", severity="INFO", message="合成抽取提示", source_ref="11")],
            source_references=[{
                "fileId": "11", "sha256": "a" * 64, "method": "PLAIN",
                "status": "COMPLETE", "charCount": 24, "pages": [],
            }],
            documents=[],
        )


class ContextAnalyzer:
    def __init__(self, results=None):
        self.results = results or []
        self.calls = []

    async def __call__(self, container, context):
        self.calls.append(context)
        index = min(len(self.calls) - 1, len(self.results) - 1)
        result = self.results[index] if self.results else {
            "status": "SUCCEEDED", "summary": "合成摘要", "abnormalItems": [], "needsInput": [],
            "warnings": [{"code": "MODEL_REVIEW", "severity": "REVIEW_REQUIRED",
                          "message": "合成模型复核提示", "sourceRef": None}],
            "sourceReferences": [],
            "modelMetadata": {"model": "synthetic-model", "promptVersion": "test-v1"},
        }
        if isinstance(result, Exception):
            raise result
        return copy.deepcopy(result)


def fixture(*, sources=None, context=None, java=None, max_runs=3):
    clock = MutableClock()
    settings = SimpleNamespace(
        llm_model="synthetic-model",
        report_concurrency=2, report_max_runs=max_runs, report_lease_seconds=300,
        report_heartbeat_seconds=30, recovery_batch_size=100,
        callback_max_attempts=8, callback_retry_base_seconds=5,
        callback_retry_max_seconds=300, java_timeout_seconds=20,
    )
    java = java or FakeJava()
    sources = sources or FakeReportSources()
    context = context or ContextAnalyzer()
    container = SimpleNamespace(settings=settings, mongo=FakeMongo(), java=java, clock=clock,
                                report_source_service=sources)
    service = ReportJobService(container, clock=clock, context_analyzer=context)
    return service, clock, sources, context, java


def body(manual="合成输入"):
    return {"reportId": 7, "inputRevision": 2, "attempt": 1,
            "idempotencyKey": "report:7:r2:a1", "manualText": manual,
            "metrics": [], "fileIds": [11, 12]}


def success_result():
    return {"summary": "完成", "abnormalItems": [], "needsInput": []}


def test_idempotency_hash_and_file_ids_survive():
    async def scenario():
        service, _, _, _, _ = fixture()
        accepted, created = await service.accept(body())
        same, again = await service.accept(body())
        assert created is True and again is False
        assert same == accepted
        stored = await service.container.mongo.ai_jobs.find_one({"jobId": accepted["jobId"]})
        assert stored["input"]["fileIds"] == [11, 12]
        with pytest.raises(JobRequestConflict):
            await service.accept(body(manual="不同输入"))
    asyncio.run(scenario())


def test_legacy_queued_job_without_file_descriptors_is_idempotent_and_recoverable():
    async def scenario():
        service, _, _, analyzer, _ = fixture(
            sources=ReportSourceService(SimpleNamespace(), SimpleNamespace()))
        now = service.clock()
        legacy = {
            "jobId": "legacy-job", "idempotencyKey": "report:7:r2:a1", "businessId": 7,
            "inputRevision": 2, "attempt": 1, "status": "QUEUED", "stage": "queued",
            "progress": 0, "createdAt": now,
            "input": {"manualText": "合成输入", "metrics": [], "fileIds": [11, 12],
                      "residentName": None},
        }
        await service.container.mongo.ai_jobs.insert_one(legacy)
        response, created = await service.accept(body())
        assert created is False and response["jobId"] == "legacy-job"
        await service.recover_once()
        stored = await service.container.mongo.ai_jobs.find_one({"jobId": "legacy-job"})
        assert stored["status"] == "NEEDS_INPUT" and stored["input"]["fileIds"] == [11, 12]
        assert stored["terminalOutcome"]["warnings"][0]["code"] == "ATTACHMENTS_REQUIRE_REGISTRATION"
        assert analyzer.calls == []
    asyncio.run(scenario())


def test_expired_lease_reclaim_and_old_fencing_cannot_project():
    async def scenario():
        service, clock, _, _, java = fixture()
        job_id = (await service.accept(body()))[0]["jobId"]
        first = await service.claim(job_id)
        assert first["fencingToken"] == 1
        assert await service.claim(job_id) is None
        clock.advance(301)
        second = await service.claim(job_id)
        assert second["fencingToken"] == 2
        assert await service.complete(first, "SUCCEEDED", success_result()) is False
        assert not service.container.mongo.report_results.docs
        assert not java.calls
        assert await service.complete(second, "SUCCEEDED", success_result()) is True
        stored = await service.container.mongo.ai_jobs.find_one({"jobId": job_id})
        assert stored["status"] == "SUCCEEDED"
        assert stored["runCount"] == 2
        assert len(service.container.mongo.report_results.docs) == 1
    asyncio.run(scenario())


def test_new_service_recovers_queued_job_after_restart():
    async def scenario():
        service, clock, _, analyzer, _ = fixture()
        job_id = (await service.accept(body()))[0]["jobId"]
        # 模拟新进程的新执行器；没有依赖第一次请求的 BackgroundTasks。
        recovered = ReportJobService(service.container, context_analyzer=analyzer, clock=clock)
        summary = await recovered.recover_once()
        assert summary["finished"] == 1
        job = await service.container.mongo.ai_jobs.find_one({"jobId": job_id})
        assert job["status"] == "SUCCEEDED" and job["syncStatus"] == "DELIVERED"
        assert len(analyzer.calls) == 1
        assert len(service.container.mongo.report_results.docs) == 1
    asyncio.run(scenario())


def test_callback_failure_never_turns_succeeded_into_failed_and_retry_pending_recovers():
    async def scenario():
        java = FakeJava(JavaUnavailable("network down"))
        service, clock, _, analyzer, _ = fixture(java=java)
        job_id = (await service.accept(body()))[0]["jobId"]
        assert await service.run_job(job_id) is True
        job = await service.container.mongo.ai_jobs.find_one({"jobId": job_id})
        assert job["status"] == "SUCCEEDED"
        assert job["syncStatus"] == "RETRY_WAIT"
        delivery = service.container.mongo.callback_deliveries.docs[0]
        assert delivery["status"] == "RETRY_WAIT"
        java.error = None
        clock.advance(10)
        assert await retry_pending(service.container) == 1
        await service.recover_once()
        job = await service.container.mongo.ai_jobs.find_one({"jobId": job_id})
        assert job["status"] == "SUCCEEDED" and job["syncStatus"] == "DELIVERED"
        assert len(analyzer.calls) == 1
    asyncio.run(scenario())


def test_deterministic_callback_4xx_exhausts_without_rerunning_model():
    async def scenario():
        java = FakeJava(JavaUnavailable("Java 400: deterministic rejection"))
        service, _, _, analyzer, _ = fixture(java=java)
        job_id = (await service.accept(body()))[0]["jobId"]
        await service.run_job(job_id)
        job = await service.container.mongo.ai_jobs.find_one({"jobId": job_id})
        assert job["status"] == "SUCCEEDED" and job["syncStatus"] == "EXHAUSTED"
        assert service.container.mongo.callback_deliveries.docs[0]["status"] == "EXHAUSTED"
        await service.recover_once()
        assert len(analyzer.calls) == 1
        assert len(java.calls) == 1
    asyncio.run(scenario())


def test_analysis_retry_wait_is_recovered_and_bounded():
    async def scenario():
        analyzer = ContextAnalyzer([LlmUnavailable("synthetic model failure"), success_result()])
        service, clock, _, _, _ = fixture(context=analyzer)
        job_id = (await service.accept(body()))[0]["jobId"]
        assert await service.run_job(job_id) is False
        job = await service.container.mongo.ai_jobs.find_one({"jobId": job_id})
        assert job["status"] == "RETRY_WAIT" and not job.get("terminalOutcome")
        clock.advance(10)
        await service.recover_once()
        job = await service.container.mongo.ai_jobs.find_one({"jobId": job_id})
        assert job["status"] == "SUCCEEDED" and job["runCount"] == 2
        assert len(analyzer.calls) == 2
    asyncio.run(scenario())


def test_expired_last_run_fails_without_running_model_again():
    async def scenario():
        service, clock, _, analyzer, _ = fixture(max_runs=1)
        job_id = (await service.accept(body()))[0]["jobId"]
        claimed = await service.claim(job_id)
        assert claimed["runCount"] == 1
        clock.advance(301)
        recovered = ReportJobService(service.container, context_analyzer=analyzer, clock=clock)
        await recovered.recover_once()
        job = await service.container.mongo.ai_jobs.find_one({"jobId": job_id})
        assert job["status"] == "FAILED"
        assert job["terminalOutcome"]["status"] == "FAILED"
        assert len(analyzer.calls) == 0
    asyncio.run(scenario())


def test_projection_failure_leaves_terminal_cas_for_later_recovery():
    async def scenario():
        service, _, _, _, _ = fixture()
        service.container.mongo.report_results.fail_next_update = True
        job_id = (await service.accept(body()))[0]["jobId"]
        assert await service.run_job(job_id) is True
        job = await service.container.mongo.ai_jobs.find_one({"jobId": job_id})
        assert job["status"] == "SUCCEEDED" and job["syncStatus"] == "PROJECTION_PENDING"
        await service.recover_once()
        job = await service.container.mongo.ai_jobs.find_one({"jobId": job_id})
        assert job["status"] == "SUCCEEDED" and job["syncStatus"] == "DELIVERED"
        assert len(service.container.mongo.report_results.docs) == 1
    asyncio.run(scenario())


def test_retry_pending_has_atomic_claim_across_overlapping_rounds():
    async def scenario():
        java = FakeJava()
        java.started = asyncio.Event()
        java.release = asyncio.Event()
        service, _, _, _, _ = fixture(java=java)
        now = service.clock()
        await service.container.mongo.callback_deliveries.insert_one({
            "eventId": "event-1", "jobId": "job-1", "status": "PENDING", "attemptCount": 0,
            "nextRetryAt": now, "payload": {"eventId": "event-1", "jobId": "job-1",
                                            "reportId": 7, "status": "SUCCEEDED"},
        })
        first = asyncio.create_task(retry_pending(service.container))
        await java.started.wait()
        assert await retry_pending(service.container) == 0
        java.release.set()
        assert await first == 1
        assert len(java.calls) == 1
        assert service.container.mongo.callback_deliveries.docs[0]["status"] == "DELIVERED"
    asyncio.run(scenario())


@pytest.mark.parametrize("message", ["Java 429: rate limited", "Java 503: restarting"])
def test_callback_429_and_5xx_use_retry_without_changing_analysis(message):
    async def scenario():
        service, _, _, _, _ = fixture(java=FakeJava(JavaUnavailable(message)))
        job_id = (await service.accept(body()))[0]["jobId"]
        await service.run_job(job_id)
        job = await service.container.mongo.ai_jobs.find_one({"jobId": job_id})
        assert job["status"] == "SUCCEEDED"
        assert service.container.mongo.callback_deliveries.docs[0]["status"] == "RETRY_WAIT"
    asyncio.run(scenario())


def test_success_and_failure_never_share_an_event_id():
    assert report_event_id("job", 1, "SUCCEEDED") != report_event_id("job", 1, "FAILED")


def test_production_pipeline_uses_claimed_coordinates_and_projects_extended_callback():
    async def scenario():
        service, _, sources, context, java = fixture()
        request = body()
        request["files"] = [{"fileId": "11", "originalName": "synthetic.txt",
                             "contentType": "text/plain", "sizeBytes": 20, "sha256": "a" * 64}]
        request["jobGrant"] = "opaque-job-grant"
        request["residentName"] = "synthetic-name-must-not-persist"
        request["binaryFiles"] = [{"content": "synthetic-binary-must-not-persist"}]
        job_id = (await service.accept(request))[0]["jobId"]
        stored = await service.container.mongo.ai_jobs.find_one({"jobId": job_id})
        assert set(stored["input"]) == {"manualText", "metrics", "fileIds", "files"}
        assert "opaque-job-grant" not in repr(stored)
        assert "synthetic-binary-must-not-persist" not in repr(stored)

        # 受理后调用方再改请求对象，不得影响已持久化的不可变描述符。
        request["manualText"] = "mutated"
        request["files"][0]["sha256"] = "b" * 64
        assert await service.run_job(job_id) is True

        call = sources.calls[0]
        assert call["report_id"] == 7 and call["input_revision"] == 2 and call["attempt"] == 1
        assert call["idempotency_key"] == "report:7:r2:a1"
        assert call["manual_text"] == "合成输入"
        assert call["files"][0]["sha256"] == "a" * 64
        assert call["legacy_file_ids"] == [11, 12]
        assert context.calls == ["血压 120/80 mmHg，仅为合成上下文"]

        job = await service.container.mongo.ai_jobs.find_one({"jobId": job_id})
        assert job["status"] == "SUCCEEDED"
        outcome = job["terminalOutcome"]
        assert [item["code"] for item in outcome["warnings"]] == ["EXTRACTION_INFO", "MODEL_REVIEW"]
        assert outcome["sourceReferences"][0]["status"] == "COMPLETE"
        assert outcome["modelMetadata"]["promptVersion"] == "test-v1"

        delivery = service.container.mongo.callback_deliveries.docs[0]
        payload = delivery["payload"]
        assert payload["warnings"] == outcome["warnings"]
        assert payload["sourceReferences"] == outcome["sourceReferences"]
        assert payload["modelMetadata"] == outcome["modelMetadata"]
        result_row = service.container.mongo.report_results.docs[0]
        assert payload["resultDigest"] == result_row["resultDigest"]
        assert len(java.calls) == 1

        # 同 eventId 重投影保持 payload/digest 不变，也不会重复投递。
        assert await service.project_terminal(job) is True
        assert len(java.calls) == 1
        assert service.container.mongo.callback_deliveries.docs[0]["payload"] == payload
    asyncio.run(scenario())


@pytest.mark.parametrize("source_status", ["NEEDS_INPUT", "FAILED"])
def test_non_ready_sources_never_invoke_model(source_status):
    async def scenario():
        source_result = SimpleNamespace(
            status=source_status, context="", documents=[],
            warnings=[ParseWarning(code="SOURCE_BLOCKED", severity="BLOCKING",
                                   message="合成来源不可读", source_ref="11")],
            source_references=[{"fileId": "11", "status": "INCOMPLETE"}],
        )
        service, _, sources, context, _ = fixture(
            sources=FakeReportSources([source_result]))
        job_id = (await service.accept(body()))[0]["jobId"]
        assert await service.run_job(job_id) is True
        job = await service.container.mongo.ai_jobs.find_one({"jobId": job_id})
        assert job["status"] == source_status
        assert job["terminalOutcome"]["warnings"][0]["code"] == "SOURCE_BLOCKED"
        assert context.calls == [] and len(sources.calls) == 1
    asyncio.run(scenario())


def test_production_legacy_file_ids_without_descriptors_require_registration():
    async def scenario():
        service, _, _, context, _ = fixture(
            sources=ReportSourceService(SimpleNamespace(), SimpleNamespace()))
        now = service.clock()
        await service.container.mongo.ai_jobs.insert_one({
            "jobId": "legacy-production", "idempotencyKey": "report:7:r2:a1", "businessId": 7,
            "inputRevision": 2, "attempt": 1, "status": "QUEUED", "stage": "queued",
            "progress": 0, "createdAt": now,
            "input": {"manualText": "合成输入", "metrics": [], "fileIds": [11, 12],
                      "jobGrant": "legacy-grant", "residentName": "legacy-name",
                      "binaryFiles": [{"content": "legacy-binary"}]},
        })
        assert await service.run_job("legacy-production") is True
        job = await service.container.mongo.ai_jobs.find_one({"jobId": "legacy-production"})
        assert job["status"] == "NEEDS_INPUT"
        warning = job["terminalOutcome"]["warnings"][0]
        assert warning["code"] == "ATTACHMENTS_REQUIRE_REGISTRATION"
        assert context.calls == []
    asyncio.run(scenario())


@pytest.mark.parametrize("error", [
    JavaUnavailable("synthetic download outage"),
    OcrWorkerError("OCR_TIMEOUT", "synthetic OCR timeout"),
])
def test_temporary_download_and_ocr_errors_retry_then_succeed(error):
    async def scenario():
        sources = FakeReportSources([error, FakeReportSources.ready()])
        service, clock, sources, context, _ = fixture(sources=sources)
        job_id = (await service.accept(body()))[0]["jobId"]
        assert await service.run_job(job_id) is False
        job = await service.container.mongo.ai_jobs.find_one({"jobId": job_id})
        assert job["status"] == "RETRY_WAIT" and not job.get("terminalOutcome")
        assert context.calls == []

        clock.advance(10)
        await service.recover_once()
        job = await service.container.mongo.ai_jobs.find_one({"jobId": job_id})
        assert job["status"] == "SUCCEEDED" and job["runCount"] == 2
        assert len(sources.calls) == 2 and len(context.calls) == 1
    asyncio.run(scenario())


def test_model_outage_stops_at_run_limit():
    async def scenario():
        context = ContextAnalyzer([LlmUnavailable("synthetic model outage")])
        service, clock, _, _, java = fixture(context=context, max_runs=1)
        job_id = (await service.accept(body()))[0]["jobId"]
        assert await service.run_job(job_id) is True
        clock.advance(10)
        await service.recover_once()
        job = await service.container.mongo.ai_jobs.find_one({"jobId": job_id})
        assert job["status"] == "FAILED" and job["runCount"] == 1
        assert len(context.calls) == 1 and len(java.calls) == 1
    asyncio.run(scenario())


@pytest.mark.parametrize("error", [
    JavaRejected("synthetic permanent rejection", status_code=404),
    OcrWorkerError("OCR_PERMANENT", "synthetic permanent OCR error", retryable=False),
    ValueError("synthetic deterministic failure"),
])
def test_deterministic_pipeline_errors_fail_without_rerunning(error):
    async def scenario():
        sources = FakeReportSources([error])
        service, _, sources, context, _ = fixture(sources=sources)
        job_id = (await service.accept(body()))[0]["jobId"]
        assert await service.run_job(job_id) is True
        job = await service.container.mongo.ai_jobs.find_one({"jobId": job_id})
        assert job["status"] == "FAILED" and job["runCount"] == 1
        await service.recover_once()
        assert len(sources.calls) == 1 and context.calls == []
    asyncio.run(scenario())


@pytest.mark.parametrize("payload,finish_reason,code", [
    ("not-json", "stop", "MODEL_OUTPUT_INVALID"),
    ("{}", "length", "MODEL_OUTPUT_TRUNCATED"),
])
def test_invalid_model_output_is_terminal_without_transient_retry(payload, finish_reason, code):
    async def scenario():
        class Chat:
            def __init__(self):
                self.calls = 0

            async def complete_detailed(self, messages, **kwargs):
                self.calls += 1
                return CompletionResult(text=payload, finish_reason=finish_reason)

        service, _, sources, _, _ = fixture()
        chat = Chat()
        service.container.chat = chat
        service.context_analyzer = analyze_context
        job_id = (await service.accept(body()))[0]["jobId"]
        assert await service.run_job(job_id) is True
        job = await service.container.mongo.ai_jobs.find_one({"jobId": job_id})
        assert job["status"] == "FAILED" and job["runCount"] == 1
        assert any(item["code"] == code for item in job["terminalOutcome"]["warnings"])
        await service.recover_once()
        assert chat.calls == 1 and len(sources.calls) == 1
    asyncio.run(scenario())


def test_blocking_model_warning_cannot_be_projected_as_succeeded():
    async def scenario():
        context = ContextAnalyzer([{
            "status": "SUCCEEDED", "summary": "不能成功", "abnormalItems": [], "needsInput": [],
            "warnings": [{"code": "MODEL_BLOCKED", "severity": "BLOCKING",
                          "message": "合成阻断告警", "sourceRef": None}],
        }])
        service, _, _, _, _ = fixture(context=context)
        job_id = (await service.accept(body()))[0]["jobId"]
        await service.run_job(job_id)
        job = await service.container.mongo.ai_jobs.find_one({"jobId": job_id})
        assert job["status"] == "NEEDS_INPUT"
        assert "合成阻断告警" in job["terminalOutcome"]["needsInput"]
    asyncio.run(scenario())


def test_legacy_terminal_restores_existing_result_instead_of_empty_callback():
    async def scenario():
        service, clock, _, _, java = fixture()
        job = {
            "jobId": "legacy-job", "idempotencyKey": "legacy-key", "businessId": 7,
            "inputRevision": 2, "attempt": 1, "status": "SUCCEEDED", "resultVersion": 1,
            "finishedAt": clock(),
        }
        await service.container.mongo.ai_jobs.insert_one(job)
        await service.container.mongo.report_results.insert_one({
            "jobId": "legacy-job", "reportId": 7, "inputRevision": 2, "attempt": 1,
            "status": "SUCCEEDED", "resultVersion": 1,
            "result": {"summary": "legacy real summary", "abnormalItems": [], "needsInput": []},
            "resultDigest": "legacy-digest", "createdAt": clock(),
        })

        await service.project_terminal(job)

        assert java.calls[0][1]["summary"] == "legacy real summary"
        row = await service.container.mongo.report_results.find_one({"jobId": "legacy-job"})
        assert row["resultDigest"] == "legacy-digest"
        stored = await service.container.mongo.ai_jobs.find_one({"jobId": "legacy-job"})
        assert stored["terminalOutcome"]["summary"] == "legacy real summary"
    asyncio.run(scenario())


def test_legacy_result_row_backfills_only_missing_coordinates_and_digest():
    async def scenario():
        service, clock, _, _, java = fixture()
        job = {
            "jobId": "legacy-old-shape", "idempotencyKey": "legacy-old-shape", "businessId": 7,
            "inputRevision": 2, "attempt": 1, "status": "SUCCEEDED", "resultVersion": 1,
            "finishedAt": clock(),
        }
        original = {"summary": "legacy complete summary", "abnormalItems": [], "needsInput": []}
        await service.container.mongo.ai_jobs.insert_one(job)
        await service.container.mongo.report_results.insert_one({
            "jobId": "legacy-old-shape", "reportId": 7, "attempt": 1, "resultVersion": 1,
            "result": original, "createdAt": clock(),
        })

        assert await service.project_terminal(job) is True

        row = await service.container.mongo.report_results.find_one({"jobId": "legacy-old-shape"})
        assert row["inputRevision"] == 2 and row["status"] == "SUCCEEDED"
        assert row["resultDigest"] == report_result_digest(original)
        assert row["result"] == original and row["reportId"] == 7 and row["attempt"] == 1
        assert java.calls[0][1]["summary"] == "legacy complete summary"
    asyncio.run(scenario())


def test_legacy_terminal_without_trusted_result_never_sends_empty_callback():
    async def scenario():
        service, clock, _, _, java = fixture()
        job = {
            "jobId": "legacy-missing", "idempotencyKey": "legacy-missing", "businessId": 7,
            "inputRevision": 2, "attempt": 1, "status": "SUCCEEDED", "resultVersion": 1,
            "finishedAt": clock(),
        }
        await service.container.mongo.ai_jobs.insert_one(job)

        assert await service.project_terminal(job) is False

        assert java.calls == []
        stored = await service.container.mongo.ai_jobs.find_one({"jobId": "legacy-missing"})
        assert stored["syncStatus"] == "REVIEW_REQUIRED"
        assert "terminalOutcome" not in stored
    asyncio.run(scenario())
