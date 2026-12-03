# 合成契约样例

实施时提供下列 JSON fixtures，并明确只使用虚构人物和体检数据：

- report-input-mixed.json：PDF + 图片 + 手工指标。
- report-result-needs-review.json：缺失单位、OCR 不确定项及来源。
- report-event-duplicate.json：同事件重复回调。
- report-event-old-attempt.json：旧尝试不能覆盖新结果。
- care-task-batch-partial.json：多老人部分成功。
- chat-events.txt：accepted/stage/delta/citation/done 的真实 SSE 格式。
- error-version-conflict.json：编辑版本冲突。

这些是计划文件名，当前没有伪造可通过校验的样例。
