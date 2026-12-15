# Vue 管理端

Vue 3 + TypeScript + Vite + Pinia + Vue Router，依赖版本以 `package-lock.json` 为准。`index.html` 是唯一 HTML 入口；`vite.config.ts` 负责构建与开发代理，Dockerfile 负责多阶段构建，Nginx 提供同源静态页面和 Java API 代理。

## 当前展示层

2026-12-04 按用户提供的五张参考图与颜色要求，从空目录重新编写全站展示层。业务 API、类型、权限与组合函数保留，当前页面、布局和共享组件统一位于 `src/ui/**`。

- 主界面使用雾蓝 `#BFDDF0`、奶白 `#FBFAF4`、玻璃蓝 `#88A8D9` 与墨黑文字；主按钮/链接使用深蓝 `#2168B0`，钴蓝 `#3080D8` 保留为装饰色，正文与辅助文字沿用 `#000000`。业务页使用紧凑卡片与表格，优先呈现标题、数据和操作。
- 护理助手独立采用淡蓝、乳白、淡紫渐变，居中问候、磨砂输入框和黑色发送按钮；会话历史按需打开为抽屉，共用主导航。
- 本地 Figtree Variable 与中文系统字体回退；设计变量使用 `--ui-*`。
- `src/ui/styles/foundation.css` 定义基础样式、设计变量与共享控件。`src/ui/styles/interactions.css` 负责滑动选中背景、交互反馈、滚动提示和加载样式。
- `src/ui/composables/interaction.ts` 和 `useWorkspaceScroll.ts` 负责选中位置、按键反馈、翻页定位与滚动进度。`src/ui/pages/dashboard/TaskTrend.vue` 和 `OverviewDistribution.vue` 分别展示任务趋势、床位或个人任务分布。
- `src/ui/layouts/MainLayout.vue`：权限导航、页面容器、功能搜索、当前账号和退出。
- `src/ui/components/`：内联 SVG 图标、弹窗、抽屉、状态标签和通知。
- `src/ui/pages/`：登录、看板、档案、床位、护理计划与任务、报告、助手、知识库、系统概览和审计查询。
- 看板图表使用 HTML/CSS/SVG 绘制并绑定业务接口数据；主管查看床位与审核任务，护理员查看本人任务，管理员只读系统资源汇总。审计页使用现有面板/筛选/抽屉控件；报告详情显示带版本核对的来源与告警。
- 页面包含窄屏导航与自适应排版；实际浏览器检查范围以验收记录为准。

交互与图表检查见 [2026-12-15 前端交互验收](../../docs/quality/25-interactions.md)。当前角色范围与验收见 [2026-12-15 工作台记录](../../docs/quality/24-workbench.md)。全站重建见 [雾蓝前端重建验收记录](../../docs/quality/14-frontend-mist-blue-rebuild.md)，后续文字对比度、信息密度与图表调整见 [可读性验收记录](../../docs/quality/15-frontend-readability-density.md)。

## 业务分层

`src/features/**` 保留 API、类型、composable 和安全工具，不再存放页面或视觉组件。各业务组合函数负责请求代次、卸载失效、权限条件、错误、重试和状态机；页面负责展示与交互。

- Cookie 会话、CSRF、`ApiError`、路由守卫、权限 key 与数据范围保持原契约。
- 统一访问同源 `/api/v1`；前端不直连 Python、MongoDB、Redis、Chroma 或模型供应商。
- AI 使用 fetch reader/SSE，保留 UTF-8 分块、事件边界、取消、断线最终查询、引用与安全 Markdown。进入助手默认显示新对话，用户可从历史抽屉继续已有会话。
- 报告继续区分执行状态与审核状态，保留不可变 revision、乐观版本和 409 处理。
- 服务器是权限最终来源，路由和按钮守卫仅改善体验。

`src/shared/api/http.ts` 与 `src/shared/stream/sse.ts` 使用 `cache: 'no-store'`。Nginx 对 `/index.html` 设置 `no-cache`，避免部署后入口引用旧 hash 资源。

## 构建与验证

业务页面按路由懒加载，Vue 相关库使用独立 vendor chunk。开发代理目标可通过 `ZYAI_DEV_API_TARGET` 覆盖，默认 `http://127.0.0.1:8080`。

```bash
npm run format:check
npm run lint
npm run typecheck
npm test
npm run test:router
npm run build
```

测试职责见 `tests/unit/README.md`。本轮执行结果、浏览器验证及未覆盖范围见 [验收记录](../../docs/quality/15-frontend-readability-density.md)。

2026-12-04 补充统一过渡：侧栏、路由、浮层、弹窗/抽屉、消息提示、图表与 AI 状态切换。验证范围见 [前端动效验收](../../docs/quality/16-frontend-motion.md)。

2026-12-04 登录页新增 Three.js 医疗玻璃构图：解剖心脏、DNA 双螺旋、前景 ECG 光线与小胶囊，使用本地代码生成的几何与灯光。`scene/anatomicalHeart.ts` 负责带起伏的不对称心室、圆唇开放血管与 10 条贴合曲面的渐细冠状血管，`scene/careSculpture.ts` 负责更大桌面构图、双拍搏动、26 组成对 DNA 细杆的实例化绘制、材质、镜头与渲染；登录页和侧栏共用用户选定的 A「柔弧 Z」品牌标识（深浅蓝双色圆角线条）。3D 模块按需导入，前台可见时持续循环，底部心跳说明和用户暂停按钮已按最新要求移除；保留后台／离屏节流、WebGL 静态回退、上下文恢复与卸载清理，不新增业务接口。本次主视觉调整以桌面为验收范围，窄屏暂不纳入。职责见 `src/ui/pages/auth/README.md`，最终验证状态与前版验证范围分别记录在 [登录主视觉记录](../../docs/quality/17-login-glass-visual.md)。

2026-12-04 清理已退出页面调用链的知识库状态适配器、任务格式化函数、首页旧标题／范围计算及 Element Plus 标签类型数据。保留现有页面、共享组件、CSS 和登录 3D 源码；对应测试改为覆盖页面实际使用的状态元数据。
