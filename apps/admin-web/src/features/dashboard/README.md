# 首页业务状态

授权统计、7 天任务趋势、床位占用与今日任务。请求走 Java 同源 API，服务端校验权限。

- `composables/useDashboard.ts`：非可视化状态、比例计算、权限判断和请求生命周期。
- `filterTodayTasks`：当前任务数组的纯搜索函数，与 `visibleTasks` 共用同一语义。
- `src/ui/pages/dashboard/DashboardPage.vue`：新看板、HTML/CSS 柱状图、SVG 床位环图、今日任务和详情抽屉。
- 统计与图表并行请求；任务独立处理失败与重试。统计、任务和详情均丢弃过期响应，scope 销毁后不再写入状态。
- 床位标签由授权入住查询补充，无权限时不发起请求；任务入口按角色指向 `/my-tasks` 或 `/care-tasks`。
- `tests/unit/dashboard-composable.test.ts` 覆盖请求竞态、详情关闭、权限、搜索、比例、账号切换和销毁失效。

旧 pages 与 components 展示代码已删除。
