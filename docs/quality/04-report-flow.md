# 报告流程验证记录

环境同 `03-e2e-results.md`。2026-12-03 实测，52 项接口断言 + 10 项浏览器断言，全部通过。

## 规则与实现对照

| 规则 | 落点 | 验证 |
|---|---|---|
| 管理员不因身份获得业务数据 | `IdentitySeeder` 移除 `resident:*`/`facility:read`/`report:*`；新增 `/bed-structure` 只返回结构 | 管理员访问列表/布局/报告均 403；床位结构可用 |
| 权限后端校验，前端只影响体验 | 每个接口 `PermissionChecker` + `ResidentAccessApi` | 护理员访问未分配老人报告返回 404 |
| 附件下载同范围 | `AuthorizedDownloadController` 按报告归属老人判定 | 上传者可下载暂存文件；他人 404；管理员 404 |
| 补充资料建新版本 | `createRevision` 递增 revision，旧 input 不改 | 提交后 PATCH 被 `BUSINESS_RULE_VIOLATION` 拒绝 |
| 审核绑定版本 | `ai_report_review` 存 revision+attempt+resultVersion | 错误版本审核返回 `VERSION_CONFLICT` |
| AI 读不出 ≠ 主管要求补充 | `execution_status=NEEDS_INPUT` 与 `review_status=NEEDS_MORE_INPUT` 分列 | 回调 NEEDS_INPUT 时 review 仍为 NOT_READY |
| 重复回调不覆盖 | `integration_callback.event_id` 唯一 + 状态判定 | 同 eventId 返回 IGNORED_DUPLICATE |
| 延迟旧回调不覆盖 | revision/attempt/resultVersion 逐级比较 | 旧 attempt、旧 revision、低 resultVersion 均 IGNORED_STALE |
| 已审核不重置 | 同版本终态回调直接 IGNORED_DUPLICATE | 确认后重复回调，review 仍 CONFIRMED |
| 审核不改护理计划 | `review` 只写 `ai_report` 与 `ai_report_review` | 审核后该老人护理计划数仍为 0 |

## 发现并修复的缺陷

1. **`/internal/**` 被 CSRF 拦截**：内部服务回调不带浏览器会话，返回 403。已在 `SecurityConfiguration` 排除，生产应改为服务签名校验。
2. **同版本重复终态回调被重复写入结果**：原判断只对非 SUCCEEDED 去重。改为所有终态同版本一律 `IGNORED_DUPLICATE`。
3. **管理员登录后白屏**：移除 `dashboard:read` 后 `homePath` 回落到 `/dashboard` 被守卫拦截，形成重定向。路由守卫改为只在目标可访问时回退。

## 未实现

Python AI 服务本体、真实 OCR、报告进度轮询的 Python 侧状态、PDF 页数校验、报告取消与对账。`ReportSubmissionPort` 当前为占位实现，只记录提交并返回模拟 jobId，不产生任何分析结果。
