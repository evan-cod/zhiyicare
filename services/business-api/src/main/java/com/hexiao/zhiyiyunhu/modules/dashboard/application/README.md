# 首页统计：应用用例

当前目录为架构骨架；下列为待实现文件，不代表已有代码。

| 计划文件 | 职责 |
|---|---|
| `DashboardApplicationService.java` | 用例编排、权限和事务边界；过大时按用例拆分 |
| `DashboardQueryService.java` | 读取和数据范围过滤 |
| `DashboardAssembler.java` | 领域/查询视图与 DTO 转换 |

只读聚合和权限范围缓存，不建立 DashboardSnapshot 业务表；使用查询投影。
