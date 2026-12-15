# Java 测试：unit

现有测试覆盖：

- 三角色权限、当前有效护理分配日期边界、入住并发与退住行锁。
- 报告状态机、四坐标审核、outbox 租约、回调去重/质量门、结果修订隔离和主动对账竞争。
- 报告提交体、不可变附件摘要、HMAC 执行坐标授权和跨报告/修订/attempt/file 重放拒绝。
- 知识文本与版本化原件授权、公开附件业务权限、内部服务令牌。
- 聊天恢复、Redis Lua 限流逻辑、审计追加与代表性埋点、护理任务去重和时间段规则。

2026-12-05 在 JDK 17 容器执行干净 `mvn clean package`：112 项通过，无失败、无错误，Spring Boot JAR 打包成功。所有测试数据均为合成数据；单元测试不证明真实模型、MySQL 或浏览器端到端行为。

`WorkbenchAccessTest.java` 验证撤销分配、主管执行限制、改派条件和乐观锁失败时不追加记录、任务每页批量查询以及按机构日期和分配隔离的缓存键。


`AdmissionConcurrencyTest` 覆盖活动护理计划/未完成任务存在时拒绝退住，以及老人状态已变化时不修改入住记录；`WorkbenchAccessTest` 覆盖任务生成提交前对老人状态再次加锁校验。
`CarePlanReadAssemblyTest` 验证护理计划列表对居民、护理项目与护理员采用批量投影查询。
`CarePlanGenerationReadinessTest` 覆盖归档计划、停用项目、结束分配护理员与无版本草稿修改的拒绝路径；`IdentitySeederRoleTest` 防止默认权限种子重新授予主管任务执行权。
`CarePlanGenerationReadinessTest` 还验证活动计划引用的护理项目不能停用。
