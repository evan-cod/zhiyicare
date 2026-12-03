# 数据设计与一致性边界

此处是逻辑模型。准确列类型、索引和迁移 SQL 由 Claude 按契约实施；不能把本表当作已创建数据库。

## 通用约定

对外 ID 为字符串；Java 可选 64 位生成策略但 JSON 不输出大整数。业务时间按 UTC 存储并在界面转为 Asia/Shanghai。MySQL 表通常含 id、created_at、updated_at、version；审计类追加写。是否软删除逐表决定，不一律加逻辑删除。

## MySQL

| 表 | 核心字段 / 约束 |
|---|---|
| sys_user / sys_role / sys_permission | 唯一账号，密码哈希，启停用；角色与权限稳定编码 |
| sys_user_role / sys_role_permission | 联合唯一绑定 |
| resident | 档案号唯一、基本信息、档案状态；健康敏感字段分级访问 |
| resident_assignment | resident_id、caregiver_id、有效区间、状态；保留分配历史 |
| assessment / assessment_template | 老人、模板版本、输入答案、人工结论、评估人；历史模板不可原地改写 |
| building / floor / room / bed | 层级关系和业务编号唯一；bed 保存 ENABLED / DISABLED |
| admission_record | 入住至退住的历史记录，入退时间、操作人 |
| active_residency | resident_id 唯一、bed_id 唯一、admission_id 唯一；用于当前在住关系和并发约束 |
| bed_transfer_record | 原床、新床、入住记录、时间、原因 |
| care_item | 护理项目字典、启停用和说明 |
| care_plan / care_plan_item | 老人、计划版本、日期范围、项目、频次和时间段；发布后修改走新版本 |
| care_task | 老人、项目、来源计划项、执行窗口、assignee、状态、dedup_key；dedup_key 唯一 |
| care_task_record | 执行结果、操作人、时间、附件引用；更正保留原始记录 |
| ai_report | 老人、input_revision、execution_status、review_status、current_attempt、current_job_id、摘要和结果引用 |
| ai_report_input / ai_report_input_file | 原始手工内容或指标，关联多个 file_id；提交后版本不可变 |
| ai_report_review | report_id、input_revision、attempt、result_version、审核人、decision（CONFIRM/REJECT/REQUEST_SUPPLEMENT）、reason、supplement_requirements、reviewed_at；审核历史追加，不覆盖旧记录 |
| file_object | 文件 ID、私有存储键、SHA256、MIME、大小、所属业务、状态；不返回磁盘路径 |
| knowledge_document / knowledge_version | 源文档、版本、导入作业、发布状态；仅指针指向已完成索引版本 |
| request_idempotency | actor、operation、key 联合唯一；request_hash、状态、响应摘要、到期时间 |
| integration_submission | 提交类型、业务 ID、幂等键、载荷版本、尝试次数和下次重试时间；与业务记录同事务 |
| integration_callback | event_id 唯一、job_id、attempt、接收状态；幂等回调收件箱 |
| audit_event | 操作人、动作、对象、结果、trace_id、脱敏差异 |

护理任务 dedup_key 默认由 residentId + careItemId + windowStart + windowEnd 规范化生成。计划 ID 不加入，以避免不同计划为同一老人重复安排同一项目。若业务允许同窗口同项目多次执行，应增加明确 occurrence 编号后修改规则；重复请求不通过换计划版本绕开约束。取消任务仍保留原键，重开走原任务的受审计操作或明确业务流程。

转床：同一事务锁定老人当前入住和相关床位，按 bedId 排序取锁，更新 active_residency 并写历史；唯一约束防止双占用。护理任务按老人分别事务提交，不承诺一个批次内跨老人全部回滚。

## MongoDB

- conversations：conversationId、ownerUserId、title、status、timestamps。
- chat_requests：conversationId、ownerUserId、clientRequestId、requestHash、status、leaseExpiresAt、fencingToken、messageId；同会话请求去重与恢复。
- messages：conversationId、messageId、requestId、role、content、citations、completionStatus；只存可展示内容。
- ai_jobs：jobId、businessId、inputRevision、attempt、status、stage、progress、leaseOwner、leaseExpiresAt、version、error、resultRef、timestamps。
- job_attempts：每次实际执行及失败阶段，区分业务手动重试 attempt 与进程内执行重试 runNo。
- report_results：jobId + resultVersion 唯一，抽取内容、字段来源、单位、参考区间、异常提示、模型/提示词/解析器版本。
- knowledge_ingestions：文档版本、分块策略、嵌入模型版本、chunk 数、错误与状态。
- callback_deliveries：eventId 唯一、jobId、attempt、payloadDigest、attemptCount、nextRetryAt、deliveredAt。

受理幂等键、业务 attempt 和消息 requestId 必须建唯一索引。更新作业通过条件原子更新；租约过期不能让旧执行者覆盖新执行者结果，需 version / fencing token 校验。

## Chroma / Redis

Chroma 记录 documentId、documentVersion、chunkId、页码/段落、内容哈希、embeddingVersion。修改嵌入模型或向量维度时创建新 collection 并重建；旧索引在新版本发布成功后回收。

Redis 键命名、锁、缓存见 database/redis/README.md。Redis 丢失不应丢失业务任务或 AI 最终结果。
