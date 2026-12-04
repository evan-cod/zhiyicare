# AI 工作台接口

- `chat.ts`：`AssistantProfile`、`Conversation`、`Citation`、`Message` 类型，以及助手资料、会话列表/创建/删除和消息历史请求。
- 助手名称、介绍与模型信息由已授权 Java 接口提供，不在展示层编造当前模型。
- 消息包含可选回答来源、检索状态、警告及引用编号；旧消息缺失来源时保留“历史回答”语义。
- 流式提问由 `../composables/useAiChat.ts` 调用共享 SSE 客户端，仍使用同源 `/api/v1/ai/conversations`。
