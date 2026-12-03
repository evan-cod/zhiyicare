# 护理项目与计划：持久化

当前目录为架构骨架；下列为待实现文件，不代表已有代码。

| 计划文件 | 职责 |
|---|---|
| `CareItemEntity.java` | 数据库行结构，字段与迁移保持一致 |
| `CarePlanEntity.java` | 数据库行结构，字段与迁移保持一致 |
| `CarePlanItemEntity.java` | 数据库行结构，字段与迁移保持一致 |
| `CarePlanMapper.java` | MyBatis-Plus 映射及必要查询 |
| `CarePlanRepositoryImpl.java` | 实现领域 Repository，封装行与领域转换 |
