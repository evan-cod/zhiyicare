# 首页概览组合式逻辑

- `useDashboard.ts`：承载首页统计、7 天趋势、今日任务、当前五项搜索、床位标签和只读详情的全部非可视化状态与请求逻辑。仅依赖 Vue、Pinia 和现有 API 模块，不依赖 Vue Router、Element Plus 或可视化组件。
- `filterTodayTasks(tasks, search)`：纯函数，去空格并忽略大小写，仅匹配当前传入任务的老人姓名和护理项目；空搜索保留原数组，不自行分页或修改输入，供 `useDashboard().visibleTasks` 使用。
- 统计、任务和详情分别使用请求代号实现 latest-request-wins；组件或 effect scope 销毁后使所有未完成请求失效。状态筛选触发任务重取，登录用户 ID 变化触发整页重取。
- `useDashboard()` 公开 `overview`、`charts`、`loading`、`errorText`、`completionRate`、`bedRate`、`tasks`、`visibleTasks`、`tasksLoading`、`tasksError`、`taskStatusFilter`、`taskSearch`、`bedLabels`、`canSeeBed`、`taskPath`、`detailVisible`、`detailLoading`、`detailError`、`selectedDetail`，以及 `load`、`loadTasks`、`openDetail`、`closeDetail`。
- 行为由 `tests/unit/dashboard-composable.test.ts` 固化，覆盖竞态、详情关闭、权限、筛选、比例计算、账号切换与销毁失效。
- `useSystemOverview.ts` 读取系统管理员可见的账号、床位结构和已发布文档数量，处理请求失败、重试和卸载。
