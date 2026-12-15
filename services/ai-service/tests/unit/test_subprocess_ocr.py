from __future__ import annotations

import os
import tempfile
import time
import unittest
from pathlib import Path

from zhiyi_ai.infrastructure.ocr.subprocess_parser import SubprocessOcr
from zhiyi_ai.parsers.ocr import OcrWorkerError
from zhiyi_ai.parsers.pdf import parse_pdf, render_pdf_pages


class SubprocessOcrTest(unittest.IsolatedAsyncioTestCase):
    fixtures = Path(__file__).parents[1] / "fixtures"

    @unittest.skipIf(os.environ.get("ZYAI_SKIP_OCR_TESTS") == "true", "OCR disabled by environment")
    async def test_real_ocr_reads_synthetic_chinese_image(self):
        content = (self.fixtures / "synthetic-report.png").read_bytes()

        pages = await SubprocessOcr(timeout_seconds=45).recognize({"report": content})

        text = pages[0].text.replace(" ", "")
        self.assertIn("血压", text)
        self.assertIn("120/80", text)
        self.assertIn("5.6", text)
        self.assertTrue(all(line.score is not None for line in pages[0].lines))

    @unittest.skipIf(os.environ.get("ZYAI_SKIP_OCR_TESTS") == "true", "OCR disabled by environment")
    async def test_real_ocr_reads_only_scanned_pdf_page(self):
        content = (self.fixtures / "synthetic-scanned-report.pdf").read_bytes()
        pages = parse_pdf(content)
        self.assertEqual("", pages[0].text)
        images = render_pdf_pages(content, [1], dpi=144)

        result = await SubprocessOcr(timeout_seconds=45).recognize({"report:1": images[1]})

        self.assertIn("120/80", result[0].text.replace(" ", ""))
        self.assertIn("血糖", result[0].text)

    async def test_timeout_kills_worker(self):
        with tempfile.TemporaryDirectory() as directory:
            worker = Path(directory) / "worker.py"
            worker.write_text("import time\ntime.sleep(60)\n", encoding="utf-8")
            started = time.monotonic()
            with self.assertRaises(OcrWorkerError) as caught:
                await SubprocessOcr(timeout_seconds=0.1, worker_path=worker).recognize({"x": b"png"})
            self.assertEqual("OCR_TIMEOUT", caught.exception.code)
            self.assertLess(time.monotonic() - started, 5)

    async def test_worker_crash_is_explicit(self):
        with tempfile.TemporaryDirectory() as directory:
            worker = Path(directory) / "worker.py"
            worker.write_text("import os\nos._exit(7)\n", encoding="utf-8")
            with self.assertRaises(OcrWorkerError) as caught:
                await SubprocessOcr(timeout_seconds=2, worker_path=worker).recognize({"x": b"png"})
            self.assertEqual("OCR_WORKER_FAILED", caught.exception.code)


if __name__ == "__main__":
    unittest.main()
