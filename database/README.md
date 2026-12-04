# 数据工程

MySQL 只由 Java 执行业务迁移；MongoDB 索引与 Chroma collection 由 AI 服务版本化管理；Redis 为可重建的辅助数据。

- mysql/migrations：迁移职责说明；当前可执行 SQL 的唯一来源是 `services/business-api/src/main/resources/db/migration/`，包含 V1–V9。
- mysql/seeds：权限和护理字典初始数据，与演示数据分开。
- mysql/fixtures：只有测试合成数据，生产禁止自动加载。
- mongodb/indexes：唯一键、查询索引、明确获准后的 TTL。
- chroma/collections：嵌入模型版本与维度、chunk 元数据、重建策略。
- redis：键、TTL、失效和锁约定。

迁移脚本必须由单一来源发布。当前 Java 直接打包其 resources 中的 Flyway 迁移，此目录不保留另一套可编辑 SQL。新增版本也写入上述 Java 目录，已应用文件禁止修改。单机部署先备份再迁移，回滚应用版本不等于回滚数据库。
