# 双向内部接口

仅内部网络开放，同时验证服务身份，不能仅凭网络隔离放行。角色与数据范围来自 Java 签发的授权上下文。建议使用独立服务凭据加短时签名委托，密钥轮换方式在部署时落实。

## Java → Python（/internal/v1）

| 方法与路径 | 内容 / 行为 |
|---|---|
| POST /report-jobs | reportId、inputRevision、attempt、idempotencyKey、input、jobGrant；202 返回 jobId/status，先持久化再受理 |
| GET /report-jobs/{jobId} | 状态、stage、progress、attempt、错误、resultVersion、syncStatus |
| GET /report-jobs/{jobId}/result | 完整结构化结果、resultVersion、resultDigest；只有终态可读结果 |
| POST /report-jobs/{jobId}/cancel | 协作式取消；重复调用幂等 |
| POST/GET /conversations | 受授权用户的会话创建和列表 |
| GET /conversations/assistant | 返回助手名称、用途说明和配置中的对话模型标识，供 Java 授权后展示 |
| GET /conversations/{id}/messages | 所有者校验后的分页历史 |
| DELETE /conversations/{id} | 所有者校验后软删除 |
| POST /conversations/{id}/messages/stream | 受信 userContext、clientRequestId、question；输出 SSE |
| GET /conversations/{id}/requests/{clientRequestId} | 用户请求持久状态和最终消息 ID |

## Python → Java（/internal/v1）

| 方法与路径 | 内容 / 行为 |
|---|---|
| POST /ai/report-events | 持久化终态回调；eventId 去重、attempt/revision 防旧结果覆盖 |
| GET /ai/files/{fileId}/content | 校验 jobGrant、业务归属和不可变文件版本；返回二进制及摘要；拒绝任意 URL 抓取 |
| GET /ai/knowledge/index-plan | 返回待处理版本及应保留索引的版本，含 versionId、documentId、versionNo、ingestStatus、chunkCount、embeddingProfile。 |
| GET /ai/knowledge/versions/{id}/source | 返回不可变的文本或文件引用。 |
| POST /ai/knowledge/versions/{id}/started | 将可处理的待导入版本标记为 RUNNING，返回 accepted。 |
| POST /ai/knowledge/versions/{id}/ingested；POST /ai/knowledge/versions/{id}/ingest-failed | 报告索引结果。成功回传 chunkCount、embeddingModel、embeddingProfile，返回 accepted；符合自动发布条件时在同一事务内切换版本。删除、退役或取消后的成功报告返回 accepted=false。 |
| GET /ai/knowledge/published-versions | 返回当前可检索的发布文档/版本，含权限和版本号 |
| POST /ai/tools/dashboard | 只读统计查询；权限范围来自当前用户委托 |
| POST /ai/tools/resident | 只读老人概况，字段白名单 |
| POST /ai/tools/care-plans | 只读计划，强制范围过滤 |
| POST /ai/tools/care-tasks | 只读任务，限制时间窗口和返回条数 |

## 回调约定

请求头包含 X-Service-Id、X-Event-Id、X-Timestamp、X-Signature；签名覆盖 HTTP 方法、规范化路径、时间、eventId 和原始 body SHA256。明确允许的时间偏差和密钥 ID。重试同 eventId，重新签名当前请求时间。

重复已处理事件返回 200。未知 reportId/jobId 对应关系、输入版本不匹配返回可分类错误并记录安全审计；旧 attempt 的合法事件返回 200/ignored，不能形成无限重试。

内部调用定义连接、读取、整体超时；只重试幂等操作，且设上限、退避与抖动。SSE 断开不透明重放模型生成。前端收到依赖错误时展示可重试状态。

健康检查建议 `/health/live` 和 `/health/ready`，仅内部暴露。依赖检查区分核心就绪与 AI 能力降级，避免因模型短暂不可用导致普通业务被整体摘除。

### 问答来源元数据（2026-12-03）

Python 在 Mongo 助手消息中保存并由历史接口返回 `answerSource`、`retrievalStatus`、
`warnings` 和引用 `sourceIndex`，Java 仅做授权与透传。SSE 同步返回这些字段，详见
`contracts/events/README.md`。无 MySQL 表结构变更。

### 知识索引维护

Python AI 服务启动后先从 Java 读取索引计划，并周期对账。Java 保存导入状态和正文，
中断的 PENDING / RUNNING 任务重启后继续处理。已就绪的版本仅在索引缺失、数量不符
或配置的嵌入模型变化时重建。已退役和已删除版本的向量自动清理；拉取计划失败时
保留现有向量。只有 MySQL 当前发布的版本可检索。
