# 系统架构与依赖规则

## 组件和所有权

浏览器 → Nginx → Java 业务服务 → Python AI 服务。

Nginx 提供 Vue 静态资源并代理 API；Java 执行登录、权限、数据范围、业务校验和内部服务调用。Python 执行 LangGraph 流程，通过 LangChain 检索适配器使用 Chroma，通过受限内部 Java 接口查询业务。

| 组件 | 唯一持有的主要数据/能力 |
|---|---|
| Java / MySQL | 用户权限、老人档案、入住、床位、护理计划任务、报告业务记录、文件元数据、审计、幂等与提交记录 |
| Java / Redis | 登录会话、短期统计缓存、护理任务创建锁、基础限流；不承担业务最终事实 |
| Python / MongoDB | 会话消息、分析作业状态、尝试记录、抽取结果和 AI 分析明细、知识导入作业、待重试回调 |
| Python / Chroma | 已发布知识版本的向量与引用元数据，可从源文档重建 |
| Java / 私有文件卷 | 原始报告、知识文档；下载必须经权限校验，禁止 Nginx 公开目录 |

Java 保存报告归属、审核及最终业务状态；Mongo 作业状态是 AI 执行状态的来源。两者不假定跨数据库原子一致，通过幂等提交、回调、主动对账达成最终一致。

## Java 内部分层

`controller → application → domain`；`infrastructure` 实现 domain 中的 Repository/Port，并负责 Mapper、数据库实体和外部适配器。application 编排事务与领域规则，controller 只解析、验证和转换协议。

每个业务模块均有 `api`（对其他模块公开的应用接口）、`controller`、`dto`、`application`、`domain`、`infrastructure`。模块之间只调用对方 api，不访问对方 Mapper/持久化实体。简单 CRUD 不强制复杂领域模型，但事务和权限必须集中在 application。

`shared` 仅容纳 ID、时间、分页、基础异常等通用类型；不得放老人或护理等业务模型。`platform` 提供安全、缓存、AI HTTP 客户端、日志等横切能力，不依赖具体业务模块。

## Python 内部分层

`api → application → graphs / retrieval / tools / parsers`，业务端口定义在 `ports`，实际数据库、模型、OCR、HTTP 和存储适配器在 `infrastructure`。API 不直接执行长时间分析，Graph 节点不直接拼业务 SQL。

图状态仅保存必要输入、引用 ID 和受控中间结果。可观测进度事件不输出模型内部推理或隐藏提示词。

## 主要链路

1. 普通业务：浏览器 → Java 权限及事务 → MySQL → 提交后失效相关 Redis 缓存。
2. AI 问答：浏览器 → Java 校验 → Python 问答图 → Chroma 检索或 Java 只读工具 → 引用校验 → SSE 返回。
3. 报告：Java 验证上传并登记 → 本地事务登记报告与提交记录 → Python 幂等受理并存 Mongo → BackgroundTasks 触发 → 抽取/分析 → 持久化结果和回调记录 → Java 幂等接收 → 护理主管审核。
4. 查询进度：浏览器轮询 Java；Java 查询/短暂缓存 Python 状态，并在任务终态时执行结果对账。前端不认识 Mongo 主键。
5. 知识导入：主管上传 → Java 登记版本 → Python 解析/分块/嵌入 → 版本校验 → Java 激活版本；回答仅检索当前已发布版本。

## 部署边界

一个 Compose 项目包含 nginx、business-api、ai-service、mysql、redis、mongodb、chromadb；前端是构建产物，由 nginx 提供。仅 nginx 对外发布端口，其他服务走内部网络。开发调试端口只绑定回环地址。

各服务独立健康检查；向量库或模型不可用时，普通 Java 业务仍可用。知识问答、业务工具和报告分析分别报告降级状态，不假装成功。
