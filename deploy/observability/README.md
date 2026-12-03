# 日志与可观测性

待实现：logging-schema.json、alerts.md、docker-log-policy.yaml（配置片段，不单独执行）。

日志字段：timestamp、level、service、environment、requestId、jobId（可选）、operation、durationMs、errorCode、message。业务 ID 必要时脱敏/最小化，绝不记录原始报告、Cookie、模型密钥、完整提示词和未脱敏对话。

基础指标：请求成功率/延迟、任务等待时间、活跃租约数、失败阶段、回调重试和滞留、缓存命中与回源、数据库连接池、SSE 活跃数、知识导入失败、磁盘剩余空间。内部指标不对公网开放。

第一版优先 Docker 标准输出收集与大小/数量轮转，明确可查询位置和保留期限；尚未实施集中日志平台，不宣称已有 ELK/Loki。是否加外部监控组件另行决定。
