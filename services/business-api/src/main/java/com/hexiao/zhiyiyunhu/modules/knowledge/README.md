# 护理知识文档发布

文件、导入、版本和发布状态；导入 READY 与已发布必须区分。

入口分层：controller → application → domain；infrastructure 实现领域端口。跨模块仅通过 api。

| 子目录 | 职责 |
|---|---|
| api | 本模块公开的应用能力与只读视图 |
| controller | HTTP 路由、参数校验与 DTO 转换 |
| dto | 请求和响应结构，符合 contracts |
| application | 用例编排、授权、事务与幂等 |
| domain | 状态、规则和外部端口 |
| infrastructure | 持久化、查询与适配器 |

正文读取：`KnowledgeController` 的 `GET /versions/{id}/content` 先校验 `knowledge:read` 或 `knowledge:manage`，
`KnowledgeService.content` 限制普通读者只能读取当前已发布且 READY 的版本；有 `knowledge:manage` 权限者可预览历史和草稿。

- `KnowledgeController.java` 验证管理员或护理主管权限，接收 Markdown/TXT，将正文作为初版原子创建。
- `KnowledgeService.java` 持久化索引任务状态；自动发布版本在 Python 成功回报后事务切换。删除先退出发布范围，再删除正文版本。
- Flyway `V9__knowledge_auto_publish.sql` 为版本增加自动发布标记，旧版本保留原发布语义。
