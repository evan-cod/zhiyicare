# 楼栋房间与床位：应用用例

当前目录为架构骨架；下列为待实现文件，不代表已有代码。

| 计划文件 | 职责 |
|---|---|
| `FacilityApplicationService.java` | 用例编排、权限和事务边界；过大时按用例拆分 |
| `FacilityQueryService.java` | 读取和数据范围过滤 |
| `FacilityAssembler.java` | 领域/查询视图与 DTO 转换 |

维护床位物理结构和启停用；当前占用由 admission 维护，组合状态由应用查询汇总。
