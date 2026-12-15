# 双向内部接口

仅内部网络开放，同时验证服务身份，不能仅凭网络隔离放行。所有 `/internal/v1/**` 请求必须携带正确的 `X-Service-Token`；Java 使用常量时间比较，缺失或错误统一 403，浏览器 Cookie 不能代替服务身份。角色与数据范围来自 Java 签发的授权上下文。文件下载还必须携带独立、短期、限业务对象、不可变版本和文件摘要的 HMAC `X-File-Grant`；报告 grant 同时绑定 attempt 与 idempotencyKey。服务令牌不能代替文件范围授权，grant 不写入 URL、Mongo 或日志。密钥只从环境注入，轮换方式在部署时落实。

## Java → Python（/internal/v1）

| 方法与路径 | 内容 / 行为 |
|---|---|
| POST /report-jobs | reportId、inputRevision、attempt、idempotencyKey、manualText、metrics、files；202 返回 jobId/status，先持久化再受理。每个 files 描述包含 fileId、originalName、contentType、sizeBytes、sha256；不内联附件正文、不持久化 grant，也不得丢弃未解析附件。 |
| GET /report-jobs/{jobId} | 状态、stage、progress、attempt、错误、resultVersion、syncStatus |
| GET /report-jobs/{jobId}/result | 完整结构化结果、resultVersion、resultDigest；只有终态可读结果 |
| POST /report-jobs/{jobId}/cancel | 协作式取消；重复调用幂等 |
| POST/GET /conversations | 受授权用户的会话创建和列表 |
| GET /conversations/assistant | 返回助手名称、用途说明和配置中的对话模型标识，供 Java 授权后展示 |
| GET /conversations/{id}/messages | 所有者校验后的分页历史 |
| DELETE /conversations/{id} | 所有者校验后软删除 |
| POST /conversations/{id}/messages/stream | 受信 userContext、clientRequestId、question；输出 SSE |
| GET /conversations/{id}/requests/{clientRequestId}?ownerUserId=... | Java 注入当前用户 ID；先校验会话归属，再按 conversationId+clientRequestId+ownerUserId 查询。返回 conversationId、clientRequestId、status、messageId、createdAt、finishedAt；不存在或不可见统一 404，不返回问题、finalResponse、worker 或 fencing 字段。 |

## Python → Java（/internal/v1）

| 方法与路径 | 内容 / 行为 |
|---|---|
| POST /ai/report-events | 持久化终态回调；eventId 去重、attempt/revision 防旧结果覆盖。payload 包含 summary、abnormalItems、needsInput、warnings、sourceReferences、modelMetadata 和 resultDigest；SUCCEEDED 必须通过附件来源完整性质量门。 |
| POST /ai/reports/{reportId}/input-revisions/{revision}/files/{fileId}/grant | body 包含 attempt、idempotencyKey；按当前报告、不可变输入修订、attempt 和附件快照即时签发短期 grant，响应为 `{grant}`。 |
| GET /ai/reports/{reportId}/input-revisions/{revision}/files/{fileId}/content | 除 X-Service-Token 外携带 `X-File-Grant`。Java 重新核对 grant 的报告、revision、attempt、idempotencyKey、fileId、sha256、有效期、ATTACHED 绑定和当前版本后流式返回二进制与 X-File-Sha256；禁止重定向和跨版本重放。 |
| GET /ai/knowledge/index-plan | 返回待处理版本及应保留索引的版本，含 versionId、documentId、versionNo、ingestStatus、chunkCount、embeddingProfile。 |
| GET /ai/knowledge/versions/{id}/source | 返回不可变的文本或文件描述符。hasFile=true 时同时返回 originalName、contentType、sizeBytes、sha256；不直接返回 grant、存储 key 或 URL。 |
| POST /ai/knowledge/versions/{id}/file-grant | 按该版本即时签发仅绑定 documentId、versionId、fileId、sha256 的短期 grant，响应为 `{grant}`。 |
| GET /ai/knowledge/versions/{id}/file/content | 携带 `X-File-Grant` 下载该版本原件，Java 再次核对版本、附件绑定和摘要，返回 X-File-Sha256 与 no-store。 |
| POST /ai/knowledge/versions/{id}/started | 将可处理的待导入版本标记为 RUNNING，返回 accepted。 |
| POST /ai/knowledge/versions/{id}/ingested；POST /ai/knowledge/versions/{id}/ingest-failed | 报告索引结果。成功回传 chunkCount、embeddingModel、embeddingProfile，返回 accepted；符合自动发布条件时在同一事务内切换版本。删除、退役或取消后的成功报告返回 accepted=false。 |
| GET /ai/knowledge/published-versions | 返回当前可检索的发布文档/版本，含权限和版本号 |
| POST /ai/tools/dashboard | 只读统计查询；权限范围来自当前用户委托 |
| POST /ai/tools/resident | 只读老人概况，字段白名单 |
| POST /ai/tools/care-plans | 只读计划，强制范围过滤 |
| POST /ai/tools/care-tasks | 只读任务，限制时间窗口和返回条数 |

## 回调约定

报告和知识均不提供通用裸 fileId 内部内容下载端点；每次取件必须走上述版本化 grant/content 路径。文件描述符缺失 sha256 或历史记录无法确认摘要时明确拒绝，不回退到无完整性校验的读取。

请求头包含 X-Service-Id、X-Event-Id、X-Timestamp、X-Signature；签名覆盖 HTTP 方法、规范化路径、时间、eventId 和原始 body SHA256。明确允许的时间偏差和密钥 ID。重试同 eventId，重新签名当前请求时间。

重复已处理事件返回 200。未知 reportId/jobId 对应关系、输入版本不匹配返回可分类错误并记录安全审计；旧 attempt 的合法事件返回 200/ignored，不能形成无限重试。

内部调用定义连接、读取、整体超时；只重试幂等操作，且设上限、退避与抖动。SSE 断开不透明重放模型生成。前端收到依赖错误时展示可重试状态。

健康检查建议 `/health/live` 和 `/health/ready`，仅内部暴露。依赖检查区分核心就绪与 AI 能力降级，避免因模型短暂不可用导致普通业务被整体摘除。

### 持久恢复与回调投递（2026-12-05）

聊天请求保存 RUNNING 租约和 fencingToken，生成期间续租；过期请求由扫描器原子标记 INTERRUPTED，旧执行者不能释放新请求或写入迟到回答。报告 QUEUED、RETRY_WAIT 和租约过期 RUNNING 由 lifespan 监督器原子领取恢复；同一 idempotencyKey 的不同输入返回 409，不能重复收费调用模型。分析终态与回调投递状态分离：结果已持久化后，回调失败只更新 delivery/syncStatus，不得把 SUCCEEDED 改成 FAILED。PENDING/RETRY_WAIT 回调由后台按 nextRetryAt 重试，网络/429/5xx 有界退避，确定性 4xx 进入 EXHAUSTED 并保留人工排查信息。上述恢复属于作业补偿，不是护理计划周期自动派发。

### 问答来源元数据（2026-12-03）

Python 在 Mongo 助手消息中保存并由历史接口返回 `answerSource`、`retrievalStatus`、
`warnings` 和引用 `sourceIndex`，Java 仅做授权与透传。SSE 同步返回这些字段，详见
`contracts/events/README.md`。无 MySQL 表结构变更。

### 知识索引维护

Python AI 服务启动后先从 Java 读取索引计划，并周期对账。Java 保存导入状态和正文，
中断的 PENDING / RUNNING 任务重启后继续处理。已就绪的版本仅在索引缺失、数量不符
或配置的嵌入模型变化时重建。已退役和已删除版本的向量自动清理；拉取计划失败时
保留现有向量。只有 MySQL 当前发布的版本可检索。
