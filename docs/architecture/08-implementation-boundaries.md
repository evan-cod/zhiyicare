# 实施细节补充与不变量

## 作业、会话和提交器竞争

- Python 会话串行化通过 Mongo 的 chat_requests 与 conversation activeRequest 条件更新实现，不依赖单进程内锁。请求记录保存 ownerUserId、conversationId、clientRequestId、requestHash、status、leaseExpiresAt 和最终 messageId。
- chat_requests 的 conversationId + clientRequestId 唯一；同会话领取 activeRequest 使用原子比较；结束或恢复器按 owner/fencing token 释放。旧请求不能释放新请求的占用。
- Java integration_submission 调度器使用数据库条件领取或行锁，保存 leaseOwner、leaseExpiresAt 和 version。多实例扫描不会造成并发无界发送；网络超时仍按同幂等键重试。
- callback_deliveries 同样领取并限制同时发送，但最终正确性依赖 Java eventId 收件箱和合法状态迁移。

## 文件与数据库事务

磁盘文件和 MySQL 不在同一事务内。文件先写临时位置、计算摘要并原子移动，元数据标记 STAGED；业务绑定后标记 ATTACHED。失败补偿和清理只处理过期且无引用对象，不能直接全量删除“非 ATTACHED”文件。

报告输入修订使用不可变 inputRevision。ai_report 指向当前修订，ai_report_input/文件关联保存历史版本；结果和审核绑定 inputRevision + attempt + resultVersion，不能只绑定 reportId。表中关联键和外键需在 SQL 阶段落实。

## 跨模块一致性

入住、转床和退住由 admission 应用层编排同一 MySQL 事务，调用其他模块公开 API。公开 API 加入调用方事务；不得各自用 REQUIRES_NEW 提前提交。退住的计划归档和未来任务取消须使用明确策略，并原子提交或显式分成可追踪补偿流程。

facility 保存床位启停用，admission 保存占用；布局查询组合状态。停用床位须在同事务中经 AdmissionApi 检查当前占用，避免 facility 与 admission 双向静态依赖：用 domain 中 BedOccupancyQueryPort，由应用启动时注册 admission 适配器，或将停用用例统一放入 admission 协调用例。实施必须选定一个方案，禁止 service 相互注入。

跨模块审计通过 AuditApi 或事务内审计端口，成功事件与业务事务一致；失败操作安全日志单独记录，不被回滚吞掉。
