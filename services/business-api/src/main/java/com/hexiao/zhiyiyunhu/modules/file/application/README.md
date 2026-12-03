# 私有文件与授权下载：应用用例

当前目录为架构骨架；下列为待实现文件，不代表已有代码。

| 计划文件 | 职责 |
|---|---|
| `FileApplicationService.java` | 用例编排、权限和事务边界；过大时按用例拆分 |
| `FileQueryService.java` | 读取和数据范围过滤 |
| `FileAssembler.java` | 领域/查询视图与 DTO 转换 |

保存原件与摘要，提供 FileAccessApi；存储适配器使用私有卷；不允许任意路径或 URL。
