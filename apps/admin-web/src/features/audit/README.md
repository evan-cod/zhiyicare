# 审计查询

权限范围内的操作记录与脱敏详情。

该模块只导出页面路由和必要公共类型；请求走 shared/api，服务端执行权限校验。

`useAudit.ts` 管理查询条件、已应用筛选、分页、请求代次和详情。`api/audit.ts` 负责同源请求，显示层位于 `src/ui/pages/audit/AuditPage.vue`。
