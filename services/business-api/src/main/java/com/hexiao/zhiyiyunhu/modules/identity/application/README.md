# 账号、角色与登录：应用用例

当前目录为架构骨架；下列为待实现文件，不代表已有代码。

| 计划文件 | 职责 |
|---|---|
| `IdentityApplicationService.java` | 用例编排、权限和事务边界；过大时按用例拆分 |
| `IdentityQueryService.java` | 读取和数据范围过滤 |
| `IdentityAssembler.java` | 领域/查询视图与 DTO 转换 |

负责账号、角色绑定和会话撤销；不授予默认临床全量权限。
