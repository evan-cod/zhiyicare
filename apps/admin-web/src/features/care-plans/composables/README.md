# 护理计划 composables

- `useCarePlans.ts`：集中维护在册老人候选与默认选中、计划读取和最新请求保护、草稿默认值与创建请求体、草稿发布、仅 ACTIVE 计划的七日任务生成、批量部分失败结果及权限门控。
- 创建、发布和生成继续调用既有 `carePlansApi` / `residentsApi` / `careTasksApi`，不改变接口参数、Cookie/CSRF 或服务端权限语义。
- 纯函数 `createPlanDraft`、`createBlankPlanItem`、`createPlanPayload`、`defaultGenerationRange` 供页面与单元测试复用。
- 新桌面展示层通过 `notifications` 使用 `src/ui/composables/toast`；测试可注入 API、时钟、确认框和通知适配器，不依赖 Element Plus。
