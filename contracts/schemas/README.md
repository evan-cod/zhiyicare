# 核心数据结构

以下是字段契约设计，实施时转换为 JSON Schema / OpenAPI models，并验证双语言序列化。

## ReportInput

`inputRevision: string`、`residentId: string`、`fileIds: string[]`、`manualText?: string`、`observations?: ObservationInput[]`。至少一项输入非空，可混合多个来源。文件类型仅允许经过校验的 PDF/JPEG/PNG；不接受用户指定的本地路径或远程 URL。

ObservationInput：`name: string`、`rawValue: string`、`unit?: string`、`referenceText?: string`、`measuredAt?: datetime`。字段名称与单位不推测纠正，应保留 raw 值。

## ReportResult

`reportId`、`jobId`、`inputRevision`、`attempt`、`resultVersion`、`summary`、`observations[]`、`warnings[]`、`sourceReferences[]`、`modelMetadata`、`generatedAt`。为兼容当前实现，`abnormalItems` 与 `needsInput` 暂时保留；新解析器同时输出 warnings/sourceReferences/modelMetadata，Java 回调与结果查询原样持久化这些可选字段，不能只写 Mongo 而丢失告警。

Observation：name、rawValue、numericValue（number/null）、unit（string/null）、referenceText（string/null）、flag（FROM_REPORT/NONE/UNCERTAIN）、source（fileId/page/bbox 或 manualFieldPath）、confidence（number/null）。AI 不得伪造量化置信度，供应商没有提供时用 null；单位转换须单独记录原值、规则和转换值。

Warning：code、severity（INFO/REVIEW_REQUIRED/BLOCKING）、message、sourceRef。BLOCKING 阻止进入正常待审核结果，进入 NEEDS_INPUT。

modelMetadata 保存模型、嵌入（如用）、提示词版本、解析器/OCR 版本，不包含密钥和隐藏系统提示词全文。

## JobProgress

jobId、reportId、attempt、inputRevision、status、stage、progress（0–100/null）、updatedAt、error（可空）、resultVersion（可空）、syncStatus。progress 为估计，SUCCEEDED 才为 100。

## Citation

type（KNOWLEDGE/BUSINESS）、documentId/documentVersion/chunkId/page（知识来源）、toolName/queriedAt（业务来源）、displayText、fileId（可选）。业务引用不暴露原始 SQL；源文件读取再次授权。

## CareTaskBatchResult

operationId、results[]；每项 residentId、createdTaskIds[]、existingTaskIds[]、status（SUCCEEDED/FAILED）、error。部分成功不使用一个笼统成功提示；每位老人是一个事务单元。

## ReportReviewRequest / ReportReviewResponse

请求：`expectedRevision`、`expectedAttempt`、`expectedResultVersion`、`expectedVersion`（报告并发版本）、`decision`（CONFIRMED/REJECTED/NEEDS_MORE_INPUT）、`comment?`。四个 expected 字段均必填，可放请求体或同名 query 参数；NEEDS_MORE_INPUT 要求非空 comment。操作人从登录身份获取，不能接受客户端伪造 reviewerId。

审核状态为 CONFIRMED/REJECTED/NEEDS_MORE_INPUT。审核历史每项包含 decision、comment、reviewerName、createdAt、inputRevision、attempt、resultVersion；报告当前审核状态与并发 version 由 ReportView 返回。仅主管可对当前 PENDING 结果提交审核，版本不符或已审核返回 409；同一版本并发审核仅一次成功。客户端遇网络超时先查审核历史，不盲目再次提交。

补充资料通过 POST /reports/{id}/revisions 创建新草稿、修改输入后 submit；旧审核始终绑定原版本，不随 current revision 指针改变。确认结果不触发护理计划写入。
