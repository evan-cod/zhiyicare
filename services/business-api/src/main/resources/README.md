# 运行资源

- `application.yml`：非敏感默认配置与环境变量引用；`ZYHH_FILE_GRANT_SECRET` 默认空，缺失或短于 32 字符时启动失败。
- `db/migration`：实际 Flyway 迁移 V1–V14。已应用版本不可改写，只能新增。
- `mapper`：MyBatis XML 查询。
- `logback-spring.xml`：日志格式与级别。

不在本目录提交真实凭据、生产日志或老人数据，也不维护第二套迁移。Compose 的密钥注入见 `deploy/env/.env.example`。
