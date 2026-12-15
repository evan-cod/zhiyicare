# 公共协议规则

- 浏览器 API 前缀 `/api/v1`，内部接口前缀 `/internal/v1`。JSON 使用 camelCase，枚举为 UPPER_SNAKE_CASE。
- ID 一律字符串，时间为含时区 RFC 3339。列表 page 从 1 开始，size 默认建议 20、最大 100；排序字段白名单，包含稳定 ID 次序。
- 成功响应：`{data, requestId}`；列表 data 为 `{items, page, size, total}`。文件二进制、SSE、204 不使用此包裹。
- 错误响应：`{error:{code,message,details,retryable},requestId}`；details 仅包含可展示的字段问题，不返回堆栈、SQL 或完整供应商响应。
- requestId 由服务端创建或验证格式后沿调用链传递；所有外部响应返回 X-Request-Id。
- 400 参数格式错误；401 未登录；403 无权执行；404 对象不存在或对象不可见；409 幂等冲突/并发版本冲突；413 过大；415 格式不支持；422 业务校验失败；429 限流；502/503 上游/依赖失败。
- 业务错误码建议：AUTH_REQUIRED、FORBIDDEN、VALIDATION_FAILED、VERSION_CONFLICT、IDEMPOTENCY_CONFLICT、TASK_CREATE_BUSY、BED_OCCUPIED、REPORT_INPUT_UNREADABLE、AI_UNAVAILABLE、UPSTREAM_TIMEOUT、SERVICE_UNAUTHORIZED、FILE_GRANT_INVALID、RATE_LIMITED。
- 429 的 details 至少包含 retryAfterSeconds，响应同时携带 Retry-After；客户端不得在 429、IDEMPOTENCY_CONFLICT 或权限错误上自动重试。
- 内部上游 404/409 必须保留不存在/幂等或版本冲突语义，不得统一翻译成 502；网络错误、超时和 5xx 才按可重试依赖故障处理。确定性 4xx 不进入自动重试。
- PUT/PATCH 等并发编辑携带 version；更新 WHERE id AND version，冲突返回 409，禁止无条件覆盖。
- 批量创建任务、报告提交/重试、知识导入使用 Idempotency-Key。范围为 actor + operation + key，存 requestHash；重复同内容返回已有结果，不同内容 409。执行中的请求返回现有 operation 状态。
- 文件 multipart 上传由 Java 接收；检查大小、后缀与真实类型、页数/像素、损坏文件和解析资源上限。文件下载使用业务授权接口，Content-Disposition 与安全文件名由服务端设置。
- 所有改变状态的浏览器请求要求会话与 CSRF 校验。内部请求不使用浏览器 Cookie，而使用服务身份和操作范围授权。
