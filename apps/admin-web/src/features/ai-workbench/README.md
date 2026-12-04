# AI 工作台

会话历史、SSE 输出、引用和错误/取消恢复。业务接口与状态编排保留在本模块，展示层位于 `src/ui/pages/ai/`；服务端仍执行权限校验。

- `api/chat.ts`：助手介绍、会话与消息请求及类型，含来源状态、检索状态、警告和引用编号。
- `composables/useAiChat.ts`：助手资料、会话初始化/选择竞态、SSE 序列去重、停止与忙碌重试、断线最终状态查询，以及卸载取消。
- `src/ui/pages/ai/AiWorkspacePage.vue`：独立淡蓝、乳白、淡紫渐变问答工作区；新对话欢迎区、业务建议和历史抽屉，共用应用主导航。
- `src/ui/pages/ai/components/AiComposer.vue`：磨砂输入框、黑色发送按钮、生成停止、中文输入法键盘保护与输入焦点。
- `src/ui/pages/ai/components/AiTranscript.vue`：安全正文、来源引用、流式状态、中断说明与无障碍播报。

引用渲染复用 `shared/utils/markdown.ts` 的清洗与 DOM 文本节点替换，禁止将来源文本当 HTML 注入。请求使用 `csrfHeaders()`（`shared/api/http.ts`），所有 API 仍由 Java 同源入口鉴权。

本轮展示层重建与验证见 [验收记录](../../../../../docs/quality/14-frontend-mist-blue-rebuild.md)。
