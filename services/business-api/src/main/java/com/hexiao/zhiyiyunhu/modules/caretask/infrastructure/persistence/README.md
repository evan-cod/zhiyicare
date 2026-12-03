# 护理任务生成与执行：持久化

当前目录为架构骨架；下列为待实现文件，不代表已有代码。

| 计划文件 | 职责 |
|---|---|
| `CareTaskEntity.java` | 数据库行结构，字段与迁移保持一致 |
| `CareTaskRecordEntity.java` | 数据库行结构，字段与迁移保持一致 |
| `CareTaskMapper.java` | MyBatis-Plus 映射及必要查询 |
| `CareTaskRepositoryImpl.java` | 实现领域 Repository，封装行与领域转换 |
