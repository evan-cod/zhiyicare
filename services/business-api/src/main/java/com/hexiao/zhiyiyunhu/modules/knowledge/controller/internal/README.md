# 知识导入内部接口

`KnowledgeInternalController.java` 在内部服务令牌保护下提供：

- `published-versions` 与 `index-plan`：Python 对账和领取索引计划。
- `versions/{id}/source`：只返回版本化正文/文件描述符，不泄露存储键。
- `versions/{id}/file-grant` 与 `file/content`：即时 HMAC 授权和流式原件下载。
- `started` / `ingested` / `ingest-failed`：回报索引进度、READY 或 FAILED；autoPublish 版本由 Java 按业务规则发布，失败不得伪造 READY。
