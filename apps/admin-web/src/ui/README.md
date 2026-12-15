# 全新展示层（2026-12-04）

按用户提供的五张参考图，从空目录重新实现全部页面、布局、共享组件和样式。只复用 `features/**` 的业务 API、类型、组合函数及共享认证/HTTP/SSE 能力；不沿用历史展示实现。

| 目录 | 职责 |
| --- | --- |
| `layouts/` | 共享导航、账号菜单、搜索与自适应布局 |
| `styles/` | 雾蓝、玻璃蓝、钴蓝、奶白与墨黑的设计变量及基础控件 |
| `components/` | 图标、状态、弹窗、抽屉和消息提示 |
| `composables/` | 消息提示、点击反馈、滑动选中背景、翻页定位和滚动进度 |
| `pages/` | 登录、看板、档案、床位、计划、任务、报告、AI、知识库与系统页面 |

AI 工作区使用独立蓝紫奶白渐变，保留主导航，会话记录按需展开。业务页采用紧凑布局，正文与辅助文字统一为标准黑色 `#000000`，标题、表头和关键数值加粗；操作蓝为 `#2168B0`；移除重复装饰文案，提高图表标签和数据的可读性。

各页面业务职责见所在目录 README；协作规则见 `CONVENTIONS.md`，重建验收见 `docs/quality/14-frontend-mist-blue-rebuild.md`，可读性与密度调整见 `docs/quality/15-frontend-readability-density.md`，标准黑色文字验收见 `docs/quality/16-frontend-black-text.md`。

过渡效果统一使用共享动效变量；侧栏、弹层、菜单、提示、图表、页签与 AI 状态切换的实现和验证见 `docs/quality/16-frontend-motion.md`。
