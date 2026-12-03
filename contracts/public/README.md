# 浏览器 → Java 接口清单

所有路径默认加 `/api/v1`。以下是建议实现的端点及职责，准确字段见领域 DTO 和 schemas；实现前生成完整 OpenAPI。所有老人相关接口执行对象范围校验。

| 模块 | 方法与路径 | 语义 |
|---|---|---|
| 登录 | GET /auth/csrf；POST /auth/login；POST /auth/logout；GET /auth/me | CSRF、会话与当前权限 |
| 用户 | GET/POST /users；GET/PATCH /users/{id}；PUT /users/{id}/roles；POST /users/{id}/password-reset | 账号、启停用、角色、重置凭据；限制管理员 |
| 权限 | GET /roles；GET /permissions | 第一版预置三类角色；不做任意权限编辑器 |
| 老人 | GET/POST /residents；GET/PATCH /residents/{id} | 档案列表、详情、创建、修改 |
| 分配 | GET/PUT /residents/{id}/assignments | 主管分配护理员；变更后失效相关授权缓存 |
| 评估 | GET /assessment-templates；GET/POST /residents/{id}/assessments；GET /assessments/{id} | 版本化评估和历史 |
| 床位配置 | GET/POST /buildings；PATCH /buildings/{id}；GET/POST /floors；PATCH /floors/{id}；GET/POST /rooms；PATCH /rooms/{id}；GET/POST /beds；PATCH /beds/{id} | 层级配置、启停用；在用对象不能直接停用 |
| 床位布局 | GET /bed-layout；GET /beds/{id} | 房间布局及当前授权入住信息 |
| 入住 | POST /admissions；GET /residents/{id}/admissions | 入住及历史 |
| 转退住 | POST /admissions/{id}/transfer；POST /admissions/{id}/discharge | 原子转床、退住释放当前占用 |
| 护理字典 | GET/POST /care-items；PATCH /care-items/{id} | 项目与停用 |
| 护理计划 | GET/POST /care-plans；GET/PATCH /care-plans/{id}；POST /care-plans/{id}/publish；POST /care-plans/{id}/archive | 草稿、版本发布、归档；只编辑草稿 |
| 护理任务 | POST /care-tasks/batches；GET /care-tasks；GET /care-tasks/{id} | 主管幂等批量生成并分配；按权限查看列表、详情及进度 |
| 执行任务 | POST /care-tasks/{id}/start；POST /care-tasks/{id}/complete；POST /care-tasks/{id}/cancel；POST /care-tasks/{id}/reassign；POST /care-tasks/{id}/reopen | 护理员开始本人任务、填写结果并完成；主管取消/改派；重开为待复核的扩展规则 |
| 执行更正 | POST /care-tasks/{id}/record-corrections | 主管授权更正已完成记录，追加历史，不覆盖原记录 |
| 首页 | GET /dashboard/overview；GET /dashboard/task-trends | 含 scope 与 dataAsOf，统计按权限过滤 |
| 文件 | POST /files；GET /files/{id}/metadata；GET /files/{id}/content | 私有上传、元数据与授权下载；上传需 purpose 和业务上下文 |
| 报告 | POST /reports；GET /reports；GET /reports/{id}；PATCH /reports/{id}/input | 草稿报告、多文件/文本/指标，只有 DRAFT 可改输入 |
| 报告修订 | POST /reports/{id}/revisions | 从已提交输入创建新的 DRAFT 修订，使用新 inputRevision；旧版本只读 |
| 提交分析 | POST /reports/{id}/submit；POST /reports/{id}/retry；POST /reports/{id}/cancel | 202 受理；retry 创建新 attempt，修正输入需新 revision |
| 进度结果 | GET /reports/{id}/progress；GET /reports/{id}/result | Java 代理 AI 状态并做必要对账 |
| 报告审核 | POST /reports/{id}/reviews；GET /reports/{id}/reviews | 确认/驳回/要求补充资料，审核绑定输入、执行和结果版本；字段见 schemas |
| 会话 | POST/GET /ai/conversations；GET /ai/conversations/{id}/messages；DELETE /ai/conversations/{id} | 本人会话和软删除 |
| 流式提问 | POST /ai/conversations/{id}/messages/stream | SSE，请求带 clientRequestId；同一会话最多一条生成中的消息 |
| 流式恢复查询 | GET /ai/conversations/{id}/requests/{clientRequestId} | 断线查询完成/中断状态；不回放 token |
| 知识文档 | POST/GET /knowledge/documents；GET /knowledge/documents/{id} | 文档登记、列表和状态 |
| 知识版本 | POST /knowledge/documents/{id}/versions；GET /knowledge/versions/{id}/progress；POST /knowledge/versions/{id}/publish；POST /knowledge/documents/{id}/unpublish | 解析、索引、发布与下线 |
| 审计 | GET /audit-events | 按角色过滤、脱敏输出 |

## 状态约束

2026-12-03 已确认上述主管制定/生成/分配/取消/改派与护理员开始/填写结果/完成的职责流程。下述状态编码为工程设计；执行中改派条件、取消后重开和更正规则未单独获用户确认，实施相关功能前需复核。

护理计划：DRAFT → ACTIVE → ARCHIVED；ACTIVE 的变更通过新草稿版本。护理任务：PENDING → IN_PROGRESS → COMPLETED；主管可按规则取消，CANCELLED 仅主管可重开至 PENDING，保留原业务键和历史；COMPLETED 不重开，错误结果通过更正记录处理。退住时必须显式处理未来护理计划与未完成任务，禁止继续给已退住老人生成新任务。

报告 executionStatus 在任务状态外增加 DRAFT、SUBMITTING；AI 的 QUEUED/RUNNING/终态由 Python 对账提供。retry 仅用于执行状态 FAILED 或 CANCELLED 且输入不变的显式重试，创建新 attempt。执行状态 NEEDS_INPUT 需要通过 revisions 创建补充输入的新修订，再 submit。人工审核状态 REJECTED 或 SUPPLEMENT_REQUIRED 不属于执行失败；后续修改/补充并重新分析须显式创建修订，不自动调用 retry。SUCCEEDED 且已确认的报告如需重新分析，也显式创建修订版，不悄悄覆盖。

上传先关联老人或知识文档草稿，不允许只凭 fileId 将别人的文件绑定到报告。临时文件与完成绑定的文件分开管理，清理任务只删除超过期限且无业务引用的临时文件。
