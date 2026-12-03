# 护理项目与计划：应用用例

当前目录为架构骨架；下列为待实现文件，不代表已有代码。

| 计划文件 | 职责 |
|---|---|
| `CarePlanApplicationService.java` | 用例编排、权限和事务边界；过大时按用例拆分 |
| `CarePlanQueryService.java` | 读取和数据范围过滤 |
| `CarePlanAssembler.java` | 领域/查询视图与 DTO 转换 |

管理计划版本及发布，供 CarePlanApi 返回可生成任务的不可变计划快照。
