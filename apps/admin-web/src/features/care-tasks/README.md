# 护理任务

批量生成、部分成功、执行、改派与记录。请求统一走 `shared/api/careTasks`，服务端执行权限校验。

## 新版展示层与业务内核

- `composables/useCareTasks.ts`：主管全机构任务的日期、状态、分页、当前列表统计，以及 `care-task:manage` 门控的取消、重开和改派；仅该权限存在时查询护理员列表。
- `composables/useMyTasks.ts`：护理员本人任务、按时间分组、执行记录，以及 `care-task:execute` 与 `assigneeId === 当前用户 ID` 的执行入口校验。
- `composables/useTaskExecution.ts`：待执行任务先开始再完成；开始成功而完成失败时保留服务端返回的 `IN_PROGRESS` 任务、结果和说明，重试只调用完成接口。
- `composables/requestGuards.ts`：列表请求代号与日期／状态／页码快照共同校验，拒绝迟到响应，并在 effect scope 销毁后使未完成请求失效。
- `src/ui/pages/care-tasks/CareTaskPage.vue`：新版主管任务页。
- `src/ui/pages/care-tasks/MyTasksPage.vue`：新版护理员任务页。
- `src/ui/pages/care-tasks/components/`：原生单选执行表单、`UiModal` 执行弹窗和 `UiDrawer` 执行记录。

新版汇总明确区分接口返回总量和当前已加载列表；完成率与状态计数只根据当前列表计算，不能解释为接口全量完成率。

旧 `pages/` 与 `components/` 展示代码已全部删除；本 feature 只保留 composable 和业务说明。

## 已确认业务流程

2026-12-03：主管制定护理计划、批量生成任务并分配护理员；护理员开始本人任务、填写执行结果并完成；主管查看进度、处理取消或改派。

界面入口与后端权限保持一致；护理员不能取消或改派任务，主管不能通过管理权限冒用护理员身份提交执行记录。具体取消／改派条件沿用现有状态限制，不把流程确认扩大为任意状态操作授权。
