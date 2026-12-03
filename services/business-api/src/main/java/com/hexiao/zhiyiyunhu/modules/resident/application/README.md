# 老人档案与护理员分配：应用用例

当前目录为架构骨架；下列为待实现文件，不代表已有代码。

| 计划文件 | 职责 |
|---|---|
| `ResidentApplicationService.java` | 用例编排、权限和事务边界；过大时按用例拆分 |
| `ResidentQueryService.java` | 读取和数据范围过滤 |
| `ResidentAssembler.java` | 领域/查询视图与 DTO 转换 |

档案和分配是其他模块授权的依据；通过 ResidentAccessApi 暴露范围检查。
