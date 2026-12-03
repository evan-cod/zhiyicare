# 本仓库的协作约定

## 当前阶段

截至 2026-12-03，业务主链路与 AI 链路均已实现并实测通过：
Java 业务服务、Python AI 服务（知识库、LangGraph 问答、报告分析）、Vue 管理端、Docker Compose。

**动手前必读 [`docs/HANDOFF.md`](docs/HANDOFF.md)**，其中有：
模块完成度清单、架构决策、14 个已修复缺陷的成因（避免重复踩坑）、下一阶段优先级。

实现状态以 `README.md` 的「已实现并验证」表和 `docs/quality/03–05` 为准。
`assessment`、`audit`、`integration` 三个 Java 模块与部分前端 feature 仍为空目录。

## 开始实现时

- 先读 `docs/HANDOFF.md`，再读 README.md、docs/01-scope.md、docs/03-decisions.md、contracts/README.md。
  `docs/handoff/01-claude-implementation.md` 是骨架阶段的旧计划，部分内容已过时，以 HANDOFF 为准。
- 按已授权阶段交付。未经要求，不引入多租户、微服务拆分、消息队列、家属端或自动医疗决策。
- 每个需求落实到模块、接口、权限、数据库变更和验收场景。
- Java 是 MySQL 业务数据的唯一写入方；Python 不直连 MySQL，不绕过 Java 权限查询业务。
- 前端不直连 Python、MongoDB、Redis、Chroma 或模型供应商；AI 入口由 Java 校验用户权限并转发。
- 业务模块通过 application 层公开接口协作，不跨模块访问 Mapper；依赖方向见架构文档。
- Python 侧的 `AsyncMongoClient`、`HTTP_1_1`、LangGraph state 默认值等约束见 HANDOFF 第 5 节，改动前先核对。
- 所有未来运行版本、启动命令和验证结果必须来自实际验证；骨架文件不代表功能完成。
- 使用脱敏或合成数据，禁止提交真实老人档案、报告、凭据和生产日志。
- 新增源代码文件时更新对应 README 的职责清单；数据库采用新增版本迁移，禁止改写已经应用的迁移。
- 遵循契约优先：先更新 contracts，再同步 Java、Python、前端与对应测试。

本文件没有要求创建子代理或另开聊天。
