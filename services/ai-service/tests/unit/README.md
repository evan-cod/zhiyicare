# Python 测试：unit

现有单元测试不调用外部模型或数据库。

| 文件 | 覆盖范围 |
|---|---|
| `test_chunker.py` | 文本分块、标题、长度边界与意图归一化 |
| `test_sse_frames.py` | SSE 格式与中文编码 |
| `test_chat_sources.py` | 来源、引用、问答流与历史，异步测试使用标准库 `IsolatedAsyncioTestCase` |

运行全部测试：`PYTHONPATH=src python -m pytest tests/unit`。以下为待实现文件，不代表已有代码。

| 计划文件 | 职责 |
|---|---|
| `test_report_quality_gate.py` | 不清晰和缺字段转 NEEDS_INPUT |
| `test_graph_routes.py` | 分支与工具白名单 |
| `test_job_transitions.py` | 合法迁移与取消 |

已实现 `test_chat_sources.py`：文档检索回退、引用编号校验、业务失败不猜测、问候及身份路由、正文先于持久化输出、断流时释放会话、来源与问答历史持久化。用 unittest 或 pytest 运行，无外部模型和数据库依赖。
