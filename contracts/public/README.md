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
| 转退住 | POST /admissions/{id}/transfer；POST /admissions/{id}/discharge | 原子转床。退住前需先归档老人 ACTIVE 护理计划、完成或取消所有 PENDING/IN_PROGRESS 任务；条件未满足返回 422 `BUSINESS_RULE_VIOLATION`，不改变入住关系；满足后原子释放床位并将档案置 LEFT。 |
| 护理字典 | GET/POST /care-items；PATCH /care-items/{id} | 项目与停用 |
| 护理计划 | GET/POST /care-plans；GET/PATCH /care-plans/{id}；POST /care-plans/{id}/publish；POST /care-plans/{id}/archive | 草稿、版本发布、归档；PATCH 草稿必须带 version；日期范围需有效；只允许启用护理项目，责任护理员必须处于该老人当前有效分配范围；新建/发布时老人须为 ACTIVE，LEFT/ARCHIVED 老人不接受新计划 |
| 护理任务 | POST /care-tasks/batches；GET /care-tasks；GET /care-tasks/{id} | 主管幂等批量生成并分配；生成时在事务内锁定仍在册老人和 ACTIVE 计划，只生成计划日期内任务；离开/归档或计划并发归档时返回逐老人业务失败，不插入任务。按权限查看列表、详情及进度 |
| 执行任务 | POST /care-tasks/{id}/start；POST /care-tasks/{id}/complete；POST /care-tasks/{id}/cancel；POST /care-tasks/{id}/reassign；POST /care-tasks/{id}/reopen | 护理员开始本人任务、填写结果并完成；主管取消/改派；重开为待复核的扩展规则 |
| 执行更正 | POST /care-tasks/{id}/record-corrections | 主管授权更正已完成记录，追加历史，不覆盖原记录 |
| 首页 | GET /dashboard/overview；GET /dashboard/task-trends | 含 scope 与 dataAsOf，统计按权限过滤 |
| 文件 | POST /files；GET /files/{id}/metadata；GET /files/{id}/content | 私有上传、元数据与授权下载；上传需 purpose 和业务上下文 |
| 报告 | POST /reports；GET /reports；GET /reports/{id}；PATCH /reports/{id}/input | 草稿报告、多文件/文本/指标，只有 DRAFT 可改输入 |
| 报告修订 | POST /reports/{id}/revisions | 从已提交输入创建新的 DRAFT 修订，使用新 inputRevision；旧版本只读 |
| 提交分析 | POST /reports/{id}/submit；POST /reports/{id}/retry；POST /reports/{id}/cancel | 202 受理；retry 创建新 attempt，修正输入需新 revision |
| 进度结果 | GET /reports/{id}/progress；GET /reports/{id}/result | Java 代理 AI 状态并做必要对账；结果按当前 revision/attempt/resultVersion 返回，包含 warnings、sourceReferences、modelMetadata |
| 报告审核 | POST /reports/{id}/reviews；GET /reports/{id}/reviews | 确认/驳回/要求补充资料，审核绑定输入、执行和结果版本；字段见 schemas |
| 会话 | POST/GET /ai/conversations；GET /ai/conversations/{id}/messages；DELETE /ai/conversations/{id} | 本人会话和软删除 |
| 助手介绍 | GET /ai/conversations/assistant | 需要 ai:chat，返回 name、description 和当前部署的 model，不含内部地址或凭据 |
| 流式提问 | POST /ai/conversations/{id}/messages/stream | SSE，请求带 clientRequestId；同一会话最多一条生成中的消息。新逻辑提问按用户限流，超限在 accepted 前返回 429，details.retryAfterSeconds 表示可重试秒数；恢复查询和同一 clientRequestId 的传输重试不重复扣额。 |
| 流式恢复查询 | GET /ai/conversations/{id}/requests/{clientRequestId} | 需要 ai:chat 且只能查本人 ACTIVE 会话。返回 clientRequestId、status（RUNNING/COMPLETED/INTERRUPTED）、messageId（可空）、finishedAt（可空）；只读持久状态，不调用模型、不回放 token。不存在、跨会话或跨用户统一 404，AI 依赖不可用返回 503。 |
| 知识文档 | POST/GET /knowledge/documents；GET /knowledge/documents/{id} | 文档登记、列表和状态。POST 可带 sourceText 原子创建文档与自动发布初版。 |
| 知识正文 | GET /knowledge/versions/{id}/content | 需 knowledge:read 或 knowledge:manage；普通读者仅可读当前已发布版本，knowledge:manage 可预览历史及未发布版本。返回 documentId、versionId、versionNo、title、publishStatus、sourceText（可空）、hasFile。不可访问或不存在返回404；文件型版本无文本时明确提示暂无正文预览。 |
| 知识原件 | GET /knowledge/versions/{id}/file/content | 按版本下载原件并再次校验发布/管理权限、文件绑定和 sha256；普通读者只能下载当前已发布 READY 版本，不使用通用 fileId 下载旁路。 |
| 知识上传 | POST /knowledge/documents/upload | 需要 knowledge:manage。multipart 单文件字段 file，可选 category。md/txt 保持原有规则：UTF-8、单文件最多 512 KiB 和 200,000 个 UTF-16 代码单元。新增 PDF/DOCX：原件最多 20 MiB，PDF 最多 30 页，只支持 DOCX 而非旧 DOC；服务端校验真实格式，Python 在本地抽取正文，抽取结果最多 200,000 个 UTF-16 代码单元。扫描/加密/损坏/超限文件标记导入 FAILED，不发布也不生成猜测正文。文件名去扩展名为标题，同名返回 409；返回 id 和 versionId 不变。 |
| 知识版本 | POST /knowledge/documents/{id}/versions；POST /knowledge/versions/{id}/retry；POST /knowledge/versions/{id}/publish；POST /knowledge/documents/{id}/unpublish | 需要 knowledge:manage。新建版本接受可选 autoPublish 和 baseVersionId（编辑所基于的最新版本，无版本时为 0，过期返回 409）；失败且未退役的版本可重试。 |
| 删除知识文档 | DELETE /knowledge/documents/{id} | 需要 knowledge:manage。删除文档和所有版本，立即退出检索范围，向量由后台对账清理；不再被引用的原件在事务提交后清理。 |
| 审计 | GET /audit-events | 需要 audit:read。支持 action、objectType、objectId、result、residentId、actorId、from/to、page/size，size 最大 100，按 createdAt DESC + id DESC 稳定分页。返回 id、actorId、action、objectType、objectId、residentId、result、detail、traceId、createdAt，不联表返回老人姓名或业务正文。ADMIN 仅看 residentId 为空的系统/配置对象；SUPERVISOR 看机构业务对象；CAREGIVER 只看本人操作且老人对象仍须当前分配可见。多角色按明确授权合并，查询参数只能缩小范围。 |

## 状态约束

2026-12-03 已确认上述主管制定/生成/分配/取消/改派与护理员开始/填写结果/完成的职责流程。下述状态编码为工程设计；执行中改派条件、取消后重开和更正规则未单独获用户确认，实施相关功能前需复核。

护理计划：DRAFT → ACTIVE → ARCHIVED；ACTIVE 的变更通过新草稿版本。护理任务：PENDING → IN_PROGRESS → COMPLETED；主管可按规则取消，CANCELLED 仅主管可重开至 PENDING，保留原业务键和历史；COMPLETED 不重开，错误结果通过更正记录处理。退住时必须显式处理未来护理计划与未完成任务，禁止继续给已退住老人生成新任务。

报告 executionStatus 在任务状态外增加 DRAFT、SUBMITTING；AI 的 QUEUED/RUNNING/终态由 Python 对账提供。retry 仅用于执行状态 FAILED 或 CANCELLED 且输入不变的显式重试，创建新 attempt。执行状态 NEEDS_INPUT 需要通过 revisions 创建补充输入的新修订，再 submit。人工审核状态 REJECTED 或 NEEDS_MORE_INPUT 不属于执行失败；后续修改/补充并重新分析须显式创建修订，不自动调用 retry。SUCCEEDED 且已确认的报告如需重新分析，也显式创建修订版，不悄悄覆盖。

上传先关联老人或知识文档草稿，不允许只凭 fileId 将别人的文件绑定到报告。临时文件与完成绑定的文件分开管理，清理任务只删除超过期限且无业务引用的临时文件。

### 护理助手回答来源（2026-12-03）

`GET /ai/conversations/{id}/messages` 的每条助手消息增加可选 `answerSource`、
`retrievalStatus`、`warnings`；citation 增加可选 `sourceIndex`。语义与 SSE 终态见
`contracts/events/README.md`。旧消息字段可为空，前端不得将其误标为通用知识。
问候、致谢、身份和模型介绍的来源为 `ASSISTANT`。2026-12-04 起的新对话轮次保存用户提问和助手回答。

### 知识正文更新

上传与管理端保存正文都创建独立的版本。保存正文时发送 Markdown 全文；历史正文可追溯。
新版本由后台自动索引，索引完成后切换发布版本。索引失败时保留当前发布内容，
管理者可查看失败状态并重试。未传 autoPublish 的旧版创建接口保留手动发布流程。
重新发布已退役版本时会先重新索引。列表对管理者返回最新版本的索引状态，
详情通过 versions 展示进度；GET 知识库接口允许 knowledge:read 或 knowledge:manage。

### 工作台、任务与操作记录（2026-12-15）

- `GET /dashboard/overview` 在原结构上增加 `overdueTasks`（跨日、到期仍为 PENDING 或 IN_PROGRESS）和可选 `pendingReviews`（仅有 report:review 的主管可见，SUCCEEDED 且 PENDING）。`dataAsOf` 带时区。今日按机构 Asia/Shanghai 的排定开始日统计，沿用任务时段的本地墙钟语义。`GET /dashboard/charts?days=14` 为实际趋势接口，窗口 1–31 天，含今日，缺日补零。护理员的任务统计与列表均限定本人负责且当前分配有效的老人，不提供机构床位使用或人员总量（旧数值字段置零，楼栋列表为空）。两接口均要求 dashboard:read。
- `GET /dashboard/system` 仅 system:manage 管理员可访问，返回 `activeUsers, enabledBeds, buildings, publishedDocuments, dataAsOf`，只读账号和结构、知识统计，无入住或老人数据。
- `GET /care-tasks?overdue=true` 按时间窗结束时间已到且未完成筛选，原有日期、状态、分页等条件取交集，省略日期时跨日。详情、执行也检查当前分配。执行仅限责任护理员，改派的目标须有该老人有效分配。改派并发冲突返回 409。任务的开始、完成、取消、重开、改派和更正分别追加 `CARE_TASK_START/COMPLETE/CANCEL/REOPEN/REASSIGN/CORRECTION`（斜线后的值同样带 CARE_TASK_ 前缀）审计，与业务记录同事务提交，不写姓名、原因和结果正文。`GET /audit-events` 保留原范围和分页契约。
- V15 补任务到期索引并撤销主管的任务执行授权，不修改既有任务或记录。以上改动不增加 AI 接口。
