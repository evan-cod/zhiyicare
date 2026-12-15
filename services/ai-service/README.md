# Python AI 服务

FastAPI 接收受信内部请求；LangGraph 编排护理问答；OpenAI 兼容 SDK 调用对话与嵌入模型；MongoDB 保存会话、报告作业和回调投递；Chroma 保存知识向量。

采用 `src` 布局，入口为 `src/zhiyi_ai/main.py`，依赖见 `pyproject.toml`，容器构建见 `Dockerfile`。Python 不访问 MySQL，不接收浏览器直接请求，不自行相信浏览器角色。

| 目录 / 文件 | 当前职责 |
|---|---|
| `api/routes` | 健康检查、会话及流式问答、恢复查询、报告作业接口 |
| `application/dependencies.py` | 进程级依赖容器与报告解析/OCR 装配 |
| `application/chat_service.py` | 请求去重、持久租约、fencing、历史与流式事件 |
| `application/chat_recovery.py` | 过期聊天请求中断与终态消息投影恢复 |
| `application/knowledge_ingest.py` | PDF/DOCX/MD/TXT 读取、分块、嵌入、索引恢复与对账 |
| `application/report_jobs.py` | 报告持久作业、原子领取、心跳、重试、终态 CAS 与结果投影 |
| `application/report_recovery.py` | 报告到期作业接管、终态结果和回调补投 |
| `application/report_sources.py` | 版本化附件下载、解析编排、来源引用和质量门 |
| `graphs/chat` | 意图路由、检索、授权业务查询、回答与引用校验 |
| `graphs/report/analyze.py` | 对完整上下文执行报告分析并保留模型元数据 |
| `parsers` | PDF 文本层、低文本页/图片 OCR、DOCX、统一文档模型 |
| `infrastructure/ocr` | 隔离 OCR 子进程、进程组超时终止与临时文件清理 |
| `infrastructure/http/java_client.py` | Java 固定内部路径、版本化 grant 和附件流式完整性校验 |
| `callbacks/java_callbacks.py` | 回调持久投递、退避和幂等事件 ID |
| `core/settings.py` | 实际被服务读取的环境配置 |

聊天、报告和知识恢复循环均在应用 lifespan 中启动并在关闭时取消。`ports`、`jobs`、`schemas`、`prompts`、`retrieval`、`observability` 等只有 README 的目录仍只是设计说明。

2026-12-05 实际验证：在临时真实 Mongo 7 上完整运行，120 项测试及 22 个子测试全部通过，无跳过。重建的 Python 3.11 镜像也通过依赖导入、镜像内置代码的 3 项 Mongo 测试及独立容器 `/health`（status/mongo/chroma 均 UP）。未执行真实模型、Chroma 检索或六服务最新镜像 E2E。详见 `docs/quality/23-backend-reliability.md`。

### 护理问答来源

无文档匹配时使用模型通用知识回答；检索故障单独提示。文档引用只接受本次检索编号，业务事实只能来自 Java 授权工具。来源元数据随 SSE、恢复查询与历史消息返回，参见 `contracts/events/README.md`。断线恢复只返回最终结果，不回放 token，也不再次调用模型。
