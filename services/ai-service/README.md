# Python AI 服务

FastAPI 接收受信内部请求；LangGraph 编排问答、报告、知识导入；LangChain 负责检索/模型适配；MongoDB 保存会话与作业；Chroma 保存向量。

未来根文件：pyproject.toml、uv.lock（确定选用 uv 后）、Dockerfile、src/zhiyi_ai/main.py。采用 src 布局，明确包初始化文件和启动入口。骨架阶段未创建可运行代码。

HTTP 入口不直接执行耗时工作；先落作业，再由 BackgroundTasks 触发统一执行器。扫描恢复器也调用同一领取逻辑。Python 不访问 MySQL，不接收浏览器直接请求，不自行相信浏览器角色。

业务无关端口在 ports；Mongo/Chroma/模型/OCR/Java HTTP 实现在 infrastructure。graphs 只通过端口调用，不读取环境变量或直接建数据库连接。进程启动时统一注入依赖并注册生命周期清理。
