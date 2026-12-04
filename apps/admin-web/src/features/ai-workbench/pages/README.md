# AI 工作台页面

本目录不含展示代码。当前页面为 `src/ui/pages/ai/AiWorkspacePage.vue`：独立蓝紫乳白渐变、居中欢迎语、建议问题与磨砂输入区。页面共用主导航，会话记录放入按需展开的抽屉。

请求与会话状态来自 `features/ai-workbench/composables/useAiChat.ts`。首次进入显示新对话；仅在用户选择历史时读取对应消息，不为欢迎页创建空会话。
