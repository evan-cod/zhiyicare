# Python AI 服务

FastAPI 接收受信内部请求；LangGraph 编排护理问答；OpenAI 兼容 SDK 调用对话与嵌入模型；MongoDB 保存会话与报告作业；Chroma 保存知识向量。

采用 `src` 布局，入口为 `src/zhiyi_ai/main.py`，依赖见 `pyproject.toml`，容器构建见 `Dockerfile`。

报告请求先保存作业，再由 `BackgroundTasks` 执行分析；知识索引由启动时注册的后台循环从 Java 领取并对账。Python 不访问 MySQL，不接收浏览器直接请求，不自行相信浏览器角色。

| 目录 / 文件 | 当前职责 |
|---|---|
| `api/routes` | 健康检查、会话及流式问答、报告作业接口 |
| `application/dependencies.py` | 进程级依赖容器 |
| `application/chat_service.py` | 请求去重、历史、流式事件与问答持久化 |
| `application/knowledge_ingest.py` | 知识分块、嵌入、索引恢复与对账 |
| `graphs/chat` | 意图路由、检索、授权业务查询、回答与引用校验 |
| `graphs/report/analyze.py` | 手工文字与指标的报告分析 |
| `infrastructure` | Mongo、Chroma、模型 SDK 与 Java HTTP 适配器 |
| `parsers` | 文本解码与分块 |
| `callbacks/java_callbacks.py` | 报告回调与重试记录；`retry_pending` 尚未接入后台调度 |
| `core/settings.py` | 实际被服务读取的环境配置 |

`ports`、`jobs`、`schemas`、`prompts`、`retrieval`、`observability` 等只有 README 的目录保留设计说明，不表示已有实现。尚未实现 OCR、报告作业恢复扫描和回调重试调度。

2026-12-04 清理：移除没有调用方的 `langchain-openai`、`python-multipart` 依赖、8 个未生效配置字段、未使用的文本扩展名常量及 10 个空包初始化文件。测试使用标准库 `IsolatedAsyncioTestCase`，移除未安装或使用的 pytest-asyncio 插件配置。保留 `langchain-core` 对 LangGraph 运行依赖的版本约束。实际检索阈值、节点与工具次数限制仍由 `graphs/chat/policies.py` 定义，启动地址与端口由 uvicorn 参数控制。

### 护理问答来源（2026-12-03）

无文档匹配时使用模型通用知识回答；检索故障单独提示。文档引用只接受本次检索编号，
业务事实只能来自 Java 授权工具。来源元数据随 SSE 与历史消息返回，参见 `contracts/events/README.md`。
`ZYAI_ANSWER_MAX_TOKENS` 默认 4096，触及上限时持久化并展示截断警告。
