# 首页统计：应用用例

当前统计按角色数据范围聚合并经 Redis scope key 缓存；系统资源统计单独由 system:manage 授权。

| 计划文件 | 职责 |
|---|---|
| `DashboardApplicationService.java` | 用例编排、权限和事务边界；过大时按用例拆分 |
| `DashboardQueryService.java` | 读取和数据范围过滤 |
| `DashboardAssembler.java` | 领域/查询视图与 DTO 转换 |

只读聚合和权限范围缓存，不建立 DashboardSnapshot 业务表；使用查询投影。
