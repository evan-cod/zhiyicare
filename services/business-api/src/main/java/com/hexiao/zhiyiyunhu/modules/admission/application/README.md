# 入住转床与退住：应用用例

当前目录为架构骨架；下列为待实现文件，不代表已有代码。

| 计划文件 | 职责 |
|---|---|
| `AdmissionApplicationService.java` | 用例编排、权限和事务边界；过大时按用例拆分 |
| `AdmissionQueryService.java` | 读取和数据范围过滤 |
| `AdmissionAssembler.java` | 领域/查询视图与 DTO 转换 |

拥有入住占用事务；调用 FacilityApi 检查可用性，ResidentApi 检查老人；处理计划和未完成任务必须显式编排。
