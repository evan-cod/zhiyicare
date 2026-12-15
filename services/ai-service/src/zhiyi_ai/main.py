"""FastAPI 入口。

- 只接受内部服务调用（X-Service-Token）。
- 启动时构建依赖容器并确保索引，关闭时释放连接。
- 耗时工作先落库再执行，HTTP 请求不直接跑完整分析。
"""

from __future__ import annotations

import asyncio
import logging
import secrets
from contextlib import asynccontextmanager

from fastapi import FastAPI, Request
from fastapi.responses import JSONResponse

from zhiyi_ai.api.routes import chat, health, reports
from zhiyi_ai.application.chat_recovery import maintain_chat_recovery
from zhiyi_ai.application.dependencies import build_container, close_container
from zhiyi_ai.application.knowledge_ingest import maintain_index
from zhiyi_ai.application.report_recovery import maintain_report_recovery
from zhiyi_ai.core.settings import get_settings

logging.basicConfig(
    level=logging.INFO,
    format="%(asctime)s %(levelname)s %(name)s - %(message)s",
)
logger = logging.getLogger(__name__)


@asynccontextmanager
async def lifespan(app: FastAPI):
    settings = get_settings()
    if not settings.llm_api_key:
        logger.warning("未配置 ZYAI_LLM_API_KEY，AI 调用会失败")
    container = build_container(settings)
    # 唯一索引是聊天/报告原子领取与幂等的前置条件，失败时不能启动恢复 worker。
    await container.mongo.ensure_indexes()
    logger.info("AI 服务就绪 model=%s embedding=%s", settings.llm_model, settings.embedding_model)
    workers = [
        asyncio.create_task(maintain_index(container)),
        asyncio.create_task(maintain_chat_recovery(container)),
        asyncio.create_task(maintain_report_recovery(container)),
    ]
    try:
        yield
    finally:
        for worker in workers:
            worker.cancel()
        await asyncio.gather(*workers, return_exceptions=True)
        await close_container()


app = FastAPI(title="智颐云护 AI 服务", version="0.1.0", lifespan=lifespan)


@app.middleware("http")
async def service_auth(request: Request, call_next):
    settings = get_settings()
    if request.url.path in ("/health", "/health/live", "/health/ready"):
        return await call_next(request)
    token = request.headers.get("X-Service-Token", "")
    if not settings.java_service_token or not secrets.compare_digest(token, settings.java_service_token):
        return JSONResponse({"detail": "服务身份校验失败"}, status_code=403)
    return await call_next(request)


app.include_router(health.router)
app.include_router(chat.router)
app.include_router(reports.router)
