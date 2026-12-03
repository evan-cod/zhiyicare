# 契约目录

这些是实现前的协议设计，不是已运行服务生成的 API 文档。

- [公共规则](common/README.md)：ID、错误、分页、时间、幂等。
- [浏览器访问 Java](public/README.md)：所有 `/api/v1` 接口。
- [内部服务接口](internal/README.md)：Java → Python、Python → Java。
- [流式事件](events/README.md)：问答 SSE。
- [报告结构](schemas/README.md)：输入、任务、输出与引用。
- [合成示例](examples/README.md)：后续契约 fixture 的放置位置。

实现阶段创建 `public/business-api.openapi.yaml`、`internal/ai-service.openapi.yaml`、`internal/business-internal.openapi.yaml`、`events/chat-sse.asyncapi.yaml` 和 `schemas/*.schema.json`。此时只提供 Markdown 约定，不能声称已完成机器可校验的 OpenAPI。

契约变更顺序：修改此处 → 后端边界模型 → 前端 API 类型 → 契约测试 → 文档。禁止由某个服务私自添加不兼容字段。允许添加可选字段，删除或改变语义需要新版本。
