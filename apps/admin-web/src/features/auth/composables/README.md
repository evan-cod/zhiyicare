# 登录组合式逻辑

- `useLogin.ts`：提供登录表单、提交状态、行内错误、演示账号显隐与填充，以及认证后的目标页恢复。
- 认证调用 `useAuthStore().login()`，共享 HTTP 客户端继续负责同源 Cookie、CSRF 和统一错误转换。
- 账号或密码原始值为空时提示；调用登录只 trim 账号，不修改密码。
- redirect 仅字符串值生效，其它类型回退到 `auth.homePath`；所有目标通过 Vue Router，导航失败转为权限提示。独立预览入口及硬跳转分支已删除。
- 错误同时保留在 `errorText` 并通过 `toast.error()` 反馈。
- 行为由 `tests/unit/auth-login.test.ts` 覆盖。
