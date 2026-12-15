"""报告作业与回调的 lifespan 恢复入口。"""

from __future__ import annotations

import asyncio
import logging

from zhiyi_ai.application.dependencies import Container
from zhiyi_ai.application.report_jobs import get_report_job_service
from zhiyi_ai.callbacks.java_callbacks import retry_pending

logger = logging.getLogger(__name__)


async def recover_reports_once(container: Container) -> dict[str, int]:
    """单轮补偿，可直接由 lifespan 或测试调用，不依赖新的 BackgroundTasks 请求。"""
    jobs = await get_report_job_service(container).recover_once()
    delivered = await retry_pending(container)
    return {**jobs, "callbacksDelivered": delivered}


async def maintain_report_recovery(container: Container) -> None:
    """由 main.py 的 lifespan 以 asyncio.create_task 启动并在关闭时取消。"""
    while True:
        try:
            await recover_reports_once(container)
        except asyncio.CancelledError:
            raise
        except Exception as exc:
            logger.warning("报告持久恢复本轮失败 exception=%s", type(exc).__name__)
        await asyncio.sleep(float(container.settings.report_recovery_interval_seconds))
