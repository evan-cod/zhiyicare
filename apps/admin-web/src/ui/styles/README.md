# 基础样式

`foundation.css` 定义 `--ui-*` 颜色、间距表现、圆角、字体，以及按钮、字段、表格、分页、状态、弹窗、抽屉、Markdown 与 toast 的基础样式。使用本地 Figtree 和系统中文字体；包含窄屏及减少动画偏好适配。

正文与辅助文字统一使用标准黑色 `#000000`（`--ui-ink`、`--ui-muted`、`--ui-text-muted`），标题、表头、激活标签及关键数值用加粗区分层级。占位文字保持不透明黑色；禁用控件以背景和边框区分状态，不再整体降低透明度。操作蓝 `--ui-blue: #2168B0`、装饰钴蓝 `--ui-accent: #3080D8`、语义状态色和深色按钮白字保留。默认面板内边距 18px、圆角 16px、区块间距 16px，保留正文可读性。

动效统一使用 `--ui-motion-fast/base/slow`（160/240/360ms）与 `--ui-ease-out`：轻反馈快、内容切换适中、布局变化稍慢。提供 ui-fade/ui-pop、ui-page-in、toast 列表过渡；原生 details 在支持 interpolate-size 和 ::details-content 的浏览器中平滑展开，不支持时保留原生操作。减少动态效果偏好关闭过渡，不用动画延迟业务清理。
