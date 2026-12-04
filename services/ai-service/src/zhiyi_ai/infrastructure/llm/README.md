# AI 服务：infrastructure/llm

已实现 `chat_client.py`（OpenAI 兼容对话调用与流式正文）和 `embedding_client.py`（批量文本嵌入）。直接使用 OpenAI SDK，不使用 LangChain 模型封装。

下列为早期规划文件，尚未实现。

| 计划文件 | 职责 |
|---|---|
| `chat_provider.py` | 可替换模型适配器 |
| `embedding_provider.py` | 嵌入模型适配器 |
| `response_validation.py` | 结构化输出校验和有限修复 |
