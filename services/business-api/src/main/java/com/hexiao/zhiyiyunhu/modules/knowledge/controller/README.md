# 护理知识文档发布：HTTP 边界

- `KnowledgeController.java`：实现 `/api/v1/knowledge` 的文档列表/详情、正文读取、正文或文件上传、版本创建、重试、发布/下线与删除，统一执行 knowledge 权限和请求校验。
- `KnowledgeFileController.java`：实现 `GET /api/v1/knowledge/versions/{id}/file/content`，按不可变版本授权下载原件并返回摘要和 no-store。

controller 不直接操作数据库；准确请求/响应见 `contracts/public/README.md`。
