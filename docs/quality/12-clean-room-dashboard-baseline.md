# 12. 净室工作台视觉基准验证

日期：2026-12-04

## 目的与范围

用户明确否定此前所有视觉版本，要求后续彻底删除展示代码并重新构建，但保留后端接口、Cookie 会话、CSRF、错误处理、权限和非展示状态机。本阶段不再修改旧页面外观，只交付一个可运行、可评审的**桌面工作台净室基准**。

预览入口：`http://localhost:5173/ui-preview.html`（开发环境）。

桌面截图：[12-clean-room-dashboard-desktop.jpg](12-clean-room-dashboard-desktop.jpg)。

旧路由暂时保留；在用户确认基准方向前，不声称完成全站替换，也不删除旧业务页面。

## 保留与抽离

保持不变：

- `src/shared/api/http.ts`：同源 Cookie、CSRF、`ApiError`、上传和响应解包。
- `src/stores/auth.ts`：会话、角色、权限和角色首页。
- 所有 `features/*/api`、共享业务 API 与 SSE 实现。
- `src/router/index.ts` 的路由守卫和权限回退。

本阶段抽离：

- `src/features/dashboard/composables/useDashboard.ts`：汇总与图表取数、任务筛选、当前五项搜索、床位权限、任务详情、请求代次和卸载失效保护。
- `src/router/navigation.ts`：三角色菜单、床位读取/配置分流、知识库权限、分组和角色/范围文案。

旧 `DashboardPage.vue`、`TodayTasks.vue`、`MainLayout.vue` 与新预览共用上述逻辑；它们的旧模板和 CSS 尚未在本阶段删除。

## 新展示层隔离

新文件位于 `src/ui/**`，只消费 `--ui-*` 变量。禁止引用：

- 旧 `src/styles/global.css`；
- 旧布局、旧页面和旧视觉组件；
- Element Plus；
- 非 `--ui-*` 的旧设计变量。

`tests/unit/ui-isolation.test.ts` 静态检查这些约束，并验证独立 HTML 与生产双入口配置。

## 视觉方向与数据语义

方向为“护理交班台”：深常绿工作导航、一体化今日交班摘要、七日护理节奏、楼栋床位和任务表。没有旧紫色、渐变、柔光或悬浮卡片装饰。

- 画布 `#f3f5f2`，表面 `#ffffff`，正文 `#152821`，弱化文字 `#5f706a`，深常绿 `#173f36`。
- 图表绿 `#008673`、橙 `#b85c24`；运行 Dataviz 校验器后， lightness、chroma、CVD、正常视觉分离和白底对比全部通过。
- 同一纵轴展示任务总数与已完成数，不使用双纵轴，不把 `total - completed` 错写成待完成。
- 交班摘要中的待执行、执行中数量直接使用后端字段。
- 图表有图例、tooltip、减少动态效果处理和可聚焦数据表。

## 自动验证

实际执行并通过：

```bash
npm --prefix apps/admin-web run format
npm --prefix apps/admin-web run format:check
npm --prefix apps/admin-web run lint
npm --prefix apps/admin-web run typecheck
npm --prefix apps/admin-web test
npm --prefix apps/admin-web run test:router
npm --prefix apps/admin-web run build
git diff --check
```

结果：

- Prettier：通过。
- ESLint：0 错误、0 警告。
- TypeScript：通过。
- Vitest：11 个文件，69 项测试全部通过。
- 真实路由测试：1 项通过。
- 生产构建：`dist/index.html` 与 `dist/ui-preview.html` 均生成。
- `git diff --check`：通过。
- `nginx -t`：在临时 `nginx:1.27-alpine` 容器中通过；仅为脱离项目网络的测试容器补充 `business-api` 主机映射，未修改项目网络或重启服务。
- 第三方 vendor 大于 500 kB 是既有构建提示，不是失败；未调高限制隐藏警告。

## 浏览器验证

使用真实本地 Cookie 会话与合成演示数据，不提交业务变更，不发送真实模型请求。

桌面 1440 × 960：

- 真实统计、楼栋床位、趋势和今日任务正确显示。
- 状态筛选切换后重新请求；无匹配状态显示明确空态。
- 搜索只过滤当前加载的任务；无结果和恢复结果均符合预期。
- 任务详情能读取老人、项目、时间、负责人和状态；关闭后焦点回到原任务。
- 图表可切换为 7 行数据表，数据表可通过 Tab 聚焦。
- 控制台无应用错误。
- 抽离后返回旧 `/dashboard` 复核，旧图表和任务仍正常渲染，控制台无错误；随后恢复新预览入口。

桌面 1280 × 900：

- 图表和任务正常渲染。
- 无页面级横向溢出。

独立审查后又修正并复核：

- 1280 × 650 短窗口下，侧栏导航可独立滚动，账号与退出按钮保持可见。
- 深色导航的键盘焦点使用独立高对比 `#9ee2c5`。
- 任务行的可访问名称包含床位、负责人、时间与状态；操作区、指标区和图例使用命名分组。
- 无床位权限时不再按位置误隐藏“负责人”表头。
- 图表初始、更新和 hover 都尊重减少动态效果，系统设置变化会触发重绘。
- 退出失败后，错误提示移到会话分支之外，不会因 `auth.me` 清空而失去提示容器，并明确服务端退出结果未确认。
- 移除未与后端 UTC 业务日统一的新日期/时刻装饰，不用本地日期给 UTC“今日”数据贴标签。
- `nginx.conf` 对 `/ui-preview.html` 增加与主入口一致的 `Cache-Control: no-cache`，防止部署后旧入口引用已删除的 hash 资源。
- 匿名预览使用精确白名单回跳 `/login?redirect=%2Fui-preview.html`；已实测退出、匿名打开预览、主管登录并整页返回新工作台，其它登录路径仍走原路由守卫。

既有 UTC 业务日和任务时间格式化属于前后端共享的非展示语义，本视觉阶段未擅自改动；若统一为机构本地时区，需要另立前后端契约与日边界测试任务。

用户后续明确“手机端不用管”，因此手机端不属于本阶段后续验收和投入范围。

## 开发环境问题

双 Vite 实例曾同时写入 `node_modules/.vite`，导致 ECharts 共享模块按不同查询版本加载，出现 `xAxis "0" not found`。停止双实例、删除生成的 `.vite` 缓存并以单实例重新预构建后，图表恢复且控制台无错误。该处理不涉及业务代码、接口或数据库。

## 下一阶段门槛

只有用户确认桌面基准方向后，才继续：

1. 逐 feature 抽离剩余页面里的非展示逻辑并补 characterization tests。
2. 在新展示层实现其余桌面页面，路由逐页切换。
3. 删除旧模板、旧全局 CSS、旧视觉组件和无用依赖。
4. 重跑三角色权限、任务、报告、知识库、AI SSE 与生产构建回归。
