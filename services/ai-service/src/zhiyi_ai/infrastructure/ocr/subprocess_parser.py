from __future__ import annotations

import asyncio
import json
import os
import signal
import sys
import tempfile
from pathlib import Path

from zhiyi_ai.parsers.ocr import OcrLine, OcrPage, OcrWorkerError


class SubprocessOcr:
    """每附件一个可终止进程；授权令牌和报告元数据不进入命令行。"""

    def __init__(self, *, timeout_seconds: float = 120.0, max_output_bytes: int = 2 * 1024 * 1024,
                 worker_path: Path | None = None) -> None:
        self.timeout_seconds = timeout_seconds
        self.max_output_bytes = max_output_bytes
        self.worker_path = worker_path or Path(__file__).with_name("worker.py")

    async def recognize(self, images: dict[str, bytes]) -> list[OcrPage]:
        if not images:
            return []
        with tempfile.TemporaryDirectory(prefix="zhiyi-ocr-") as directory:
            work = Path(directory)
            manifest_images = []
            for index, (source_ref, content) in enumerate(images.items()):
                path = work / f"image-{index}.png"
                path.write_bytes(content)
                manifest_images.append({"sourceRef": source_ref, "path": path.name})
            output = work / "result.json"
            manifest = work / "manifest.json"
            manifest.write_text(json.dumps({"images": manifest_images, "output": output.name}),
                                encoding="utf-8")
            environment = os.environ.copy()
            environment.update({"OMP_NUM_THREADS": "1", "OPENBLAS_NUM_THREADS": "1", "MKL_NUM_THREADS": "1"})
            process = await asyncio.create_subprocess_exec(
                sys.executable, "-I", str(self.worker_path), str(manifest),
                cwd=work,
                env=environment,
                stdout=asyncio.subprocess.DEVNULL,
                stderr=asyncio.subprocess.DEVNULL,
                start_new_session=os.name == "posix",
            )
            try:
                await asyncio.wait_for(process.wait(), timeout=self.timeout_seconds)
            except (asyncio.TimeoutError, asyncio.CancelledError):
                await self._terminate(process)
                if asyncio.current_task().cancelling():
                    raise
                raise OcrWorkerError("OCR_TIMEOUT", "OCR 识别超时，请减少页数或稍后重试")
            if process.returncode != 0:
                raise OcrWorkerError("OCR_WORKER_FAILED", "OCR 处理进程异常退出")
            if not output.exists() or output.stat().st_size > self.max_output_bytes:
                raise OcrWorkerError("OCR_OUTPUT_INVALID", "OCR 没有返回有效结果")
            try:
                payload = json.loads(output.read_text(encoding="utf-8"))
            except (OSError, json.JSONDecodeError) as exc:
                raise OcrWorkerError("OCR_OUTPUT_INVALID", "OCR 返回了无法解析的结果") from exc
            if payload.get("error"):
                error = payload["error"]
                raise OcrWorkerError(str(error.get("code") or "OCR_FAILED"),
                                     str(error.get("message") or "OCR 识别失败"))
            pages = []
            for item in payload.get("pages", []):
                lines = tuple(OcrLine(
                    text=str(line["text"]),
                    score=float(line["score"]) if line.get("score") is not None else None,
                    box=line.get("box"),
                ) for line in item.get("lines", []))
                pages.append(OcrPage(source_ref=str(item["sourceRef"]), lines=lines))
            if {page.source_ref for page in pages} != set(images):
                raise OcrWorkerError("OCR_OUTPUT_INVALID", "OCR 返回的页面来源不完整")
            return pages

    @staticmethod
    async def _terminate(process: asyncio.subprocess.Process) -> None:
        if process.returncode is None:
            if os.name == "posix":
                try:
                    os.killpg(process.pid, signal.SIGKILL)
                except ProcessLookupError:
                    pass
            else:
                process.kill()
        await process.wait()
