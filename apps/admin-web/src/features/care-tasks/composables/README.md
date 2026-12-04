# 护理任务组合式逻辑

| 文件 | 职责 |
|---|---|
| `useCareTasks.ts` | 主管列表、筛选、分页、当前列表统计、护理员查询及取消／重开／改派权限与请求编排 |
| `useMyTasks.ts` | 本人任务、执行入口身份校验、时间线分组、执行记录和详情竞态 |
| `useTaskExecution.ts` | `PENDING → IN_PROGRESS → COMPLETED` 提交编排；部分失败保留执行中任务与表单供重试 |
| `requestGuards.ts` | latest-request-wins，同时核对日期、标准化状态与页码；销毁时失效 |
| `careTaskText.ts` | 操作可访问名称所需的老人和护理项目上下文；时间与状态展示由共享工具负责 |

所有接口签名和状态流转均来自 `shared/api/careTasks`。组合式逻辑不依赖 Element Plus、旧页面或旧视觉组件。行为由 `tests/unit/care-tasks.test.ts` 覆盖。
