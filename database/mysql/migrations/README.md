# MySQL 版本迁移计划

计划文件（尚无 SQL）：

1. V001__identity_and_audit.sql：账号、角色权限、审计。
2. V002__residents_and_assignments.sql：档案、分配、评估模板与记录。
3. V003__beds_and_admissions.sql：楼栋房间床位、当前占用、入住历史。
4. V004__care_plans_and_tasks.sql：护理项目、计划版本、任务与记录、业务唯一键。
5. V005__files_reports_and_reviews.sql：文件、报告输入版本、审核。
6. V006__integration_and_idempotency.sql：提交 outbox、回调 inbox、请求幂等。
7. V007__knowledge_documents.sql：知识文档、版本和发布指针。

验收：全新数据库能顺序迁移；升级已有版本不丢数据；重复部署不重复建表；外键/索引与逻辑模型一致。逻辑关联如不采用数据库外键，须记录理由并提供完整性检查。
