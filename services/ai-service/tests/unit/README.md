# Python 测试：unit

现有单元测试不调用外部模型或业务数据库；异步场景使用标准库 `IsolatedAsyncioTestCase`。

| 文件 / 分组 | 覆盖范围 |
|---|---|
| `test_chunker.py` / `test_sse_frames.py` | 分块、长度边界、SSE 格式与中文编码 |
| `test_chat_sources.py` / `test_chat_recovery.py` | 问答来源、引用、历史清洗与追问、工具参数边界、租约恢复、旧 worker fencing |
| `test_knowledge_ingest.py` / `test_java_knowledge_file.py` | 文本限制、版本化知识下载、grant 和完整性校验 |
| `test_document_parsers.py` / `test_document_quality_gate.py` | PDF/DOCX/图片解析、文本层优先、来源完整性 |
| `test_subprocess_ocr.py` | 本地 OCR 子进程、硬超时和清理 |
| `test_report_sources.py` / `test_report_analysis_quality.py` | 报告附件编排、质量门、错误分类和模型元数据 |
| `test_report_recovery.py` | 报告终态恢复、可信旧结果保留、回调补偿 |
| `test_java_report_file.py` | 版本化报告 grant/content、大小和 SHA-256 校验 |

2026-12-05 最终全量运行：120 项通过、22 个子测试通过，包含真实 Mongo 3 项，无跳过。测试均使用合成数据。
