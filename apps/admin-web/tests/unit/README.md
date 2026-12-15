# 前端测试：unit

运行：

```bash
npm test
npm run test:router
```

| 文件                           | 覆盖                                                                                                                                     |
| ------------------------------ | ---------------------------------------------------------------------------------------------------------------------------------------- |
| `router.test.mjs`              | 用实际路由与账号 store 验证三角色首页、管理员无权页面回退、匿名跳转、首页权限异常时中止导航。                                            |
| `navigation.test.ts`           | 三角色导航、床位读取/配置入口、知识库双权限、分组、嵌套路径激活与角色/数据范围文案。                                                     |
| `dashboard-composable.test.ts` | 工作台取数、完成率与床位率、当前任务搜索、权限、请求竞态、详情关闭和卸载失效保护。                                                       |
| `beds-composable.test.ts`      | 布局/纯结构权限、受限入住隐私、统计、请求竞态、弹窗取消与失败、精确变更参数、退住取消及重复提交守卫。                                    |
| `care-plans.test.ts`           | 老人默认选择与探测竞态、计划切换最新请求、草稿默认值/请求体/错误、发布确认与权限、ACTIVE-only 七日生成及部分批量结果。                   |
| `care-plans-page.test.ts`      | 紧凑老人选择弹窗的姓名/档案号搜索、取消与切换、切换后清除状态筛选、按权限显示计划操作、读取失败与空计划区分及重试。                      |
| `ui-isolation.test.ts`         | 全站展示层不引用旧页面、布局、视觉组件、Element Plus 或旧设计变量；主应用保持唯一 HTML 入口。                                            |
| `care-tasks.test.ts`           | 任务开始后的完成失败重试、筛选竞态、当前列表统计、本人执行权限、操作名称与列布局行为。                                                   |
| `reports.test.ts`              | 净室报告原生文件上传与 20 MiB 校验、不可变 revision、FAILED 原版本重试、初始错误/404、请求竞态与轮询清理、审核三元组/409、老人候选恢复。 |
| `knowledge-page.test.ts`       | 文档切换/关闭时的发布刷新竞态、窄屏卡片可访问名称与共享状态映射。                                                                        |
| `sse.test.ts`                  | SSE 帧解析：跨分片半个汉字、多行 data、同包多事件、注释行、无尾空行终帧、409 与其它非 2xx 错误文案。                                     |
| `http.test.ts`                 | 请求信封解包、查询参数跳过空值、写请求带 CSRF 头、204、业务错误 → `ApiError`、网络异常可重试、非 JSON 响应。                             |
| `status.test.ts`               | 状态表已知/未知/空值的文案与色调兜底。                                                                                                   |
| `chat-sources.test.ts`         | 新 AI 消息区的引用编号与原文提示、安全 HTML 渲染、非逐字流式播报、键盘引用控件与旧消息兼容。                                             |
| `ai-chat-composable.test.ts`   | 会话初始化/历史选择竞态、clientRequestId、SSE 去重与终态、停止后立即追问的忙碌重试、断线最终查询和部分回答保留。                         |
| `ai-composer.test.ts`          | Enter/Shift+Enter、IME 组合输入、生成/加载状态与 v-model 提交保护。                                                                      |
| `knowledge-markdown.test.ts`   | 正文排版、参考链接及脚本/危险 URL 清洗。                                                                                                 |
| `auth-login.test.ts`           | 登录校验、演示账号与职责预览同步、手动改凭据清除选中、密码可见切换、角色首页、redirect、导航失败、行内错误、提交禁用与重复提交保护。     |
| `residents.test.ts`            | 老人列表/详情竞态、独立入住历史、权限、表单版本、脱敏证件与护理员分配。                                                                  |
| `system-page.test.ts`          | 管理员静态功能、本地时钟清理、无虚构业务请求。                                                                                           |
| `ui-primitives.test.ts`        | 状态标签语义、toast 自动消失、错误播报与手动关闭。                                                                                       |

CI 见仓库根 `.github/workflows/web.yml`：格式、lint、`vue-tsc`、Vitest、路由测试、生产构建。

- `ai-workspace.test.ts`：新对话欢迎页不会被延迟历史列表覆盖，只有明确选择才载入历史；建议问题只填入输入框并移动焦点。

- `ui-modal.test.ts`：挂载真实 UiModal / UiDrawer，验证可选 Boolean 优先级、open 与 v-model、关闭事件、busy 防关闭、Esc 与遮罩、Tab 焦点循环、关闭和卸载后的焦点归还。jsdom 补原生 dialog API 的 open、close 和焦点语义；模拟递增事件时间戳，避免同一毫秒内挂载与点击被 Vue 事件保护过滤。不替换被测组件。

动效回归补充：`ui-modal.test.ts` 覆盖离场模态、内容保留、快速重开、兜底关闭、减少动态效果和 after-close；`ui-primitives.test.ts` 验证提示立即退出消息状态、离场不可操作并最终移除。AI 测试还覆盖跨欢迎/历史切换的同一输入框、抽屉关闭后的聚焦、发送/停止按钮焦点和 SSE 增量保留同一消息节点。

- `ai-transcript-motion.test.ts`：12 项回答呈现与滚动回归：单包 delta+done 渐进显示、历史/减少动态效果即时呈现、停止/切换/卸载清理、来源就绪后才可点、滚轮/键盘/触摸/滚动条意图暂停、返回最新、视口增高 clamp 不误暂停及缓动可中断。

2026-12-15 增加 `audit.test.ts` 验证操作记录权限导航、北京时间日期范围及大整数编号。任务、报告、知识库用例增加跨日分页、分析结果版本核对和文档格式限制。

2026-12-15 新增 `types.test.ts` 固化 Asia/Shanghai 日期换日边界。
Asia/Shanghai 换日测试同样覆盖护理计划默认日期与 7 日任务生成范围。

- `dashboard-interaction.test.ts` 覆盖柱线切换、零值、日期固定与键盘、主管楼栋预览与复位、护理员状态联动、快速点击和减少动态效果。
- `knowledge-page.test.ts` 补充拖放暂存、逐份移除和确认后上传的回归用例。
