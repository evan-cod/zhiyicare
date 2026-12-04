# AI 工作台局部组件

本目录不含视觉组件。当前展示组件位于 `src/ui/pages/ai/components/`：

- `AiComposer.vue`：输入框、发送/停止按钮、Enter 与 Shift+Enter、中文输入法候选保护和输入焦点。
- `AiTranscript.vue`：消息正文、来源、可展开引用、生成阶段、中断提示及无障碍播报。

会话历史由 `AiWorkspacePage.vue` 的抽屉呈现，不新增永久的第二侧栏。安全 Markdown 继续复用 `shared/utils/markdown.ts`。
