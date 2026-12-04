# 登录与会话

登录、退出、恢复当前身份。请求走 shared/api，服务端校验权限；认证状态由 `stores/auth.ts` 管理。

- `composables/useLogin.ts`：登录校验、演示账号、错误反馈及安全跳转。
- `src/ui/pages/auth/LoginPage.vue`：全新雾蓝奶白登录页，复用登录编排。

旧 pages 展示代码已删除。
