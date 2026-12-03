# 护理任务生成与执行：应用用例

当前目录为架构骨架；下列为待实现文件，不代表已有代码。

| 计划文件 | 职责 |
|---|---|
| `CareTaskApplicationService.java` | 用例编排、权限和事务边界；过大时按用例拆分 |
| `CareTaskQueryService.java` | 读取和数据范围过滤 |
| `CareTaskAssembler.java` | 领域/查询视图与 DTO 转换 |

按老人锁、事务、唯一业务键三者配合；执行权限需同时校验老人范围和责任人。
