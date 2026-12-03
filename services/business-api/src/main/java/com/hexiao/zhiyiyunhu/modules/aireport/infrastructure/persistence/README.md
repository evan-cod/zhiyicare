# 报告业务流程与审核：持久化

当前目录为架构骨架；下列为待实现文件，不代表已有代码。

| 计划文件 | 职责 |
|---|---|
| `AiReportEntity.java` | 数据库行结构，字段与迁移保持一致 |
| `ReportInputEntity.java` | 数据库行结构，字段与迁移保持一致 |
| `ReportReviewEntity.java` | 数据库行结构，字段与迁移保持一致 |
| `AiReportMapper.java` | MyBatis-Plus 映射及必要查询 |
| `AiReportRepositoryImpl.java` | 实现领域 Repository，封装行与领域转换 |
