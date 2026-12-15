# Java 测试：integration

`RateLimiterRedisIT.java` 在显式设置 `ZYHH_TEST_REDIS_HOST` 后连接真实 Redis，可选配置端口和密码，只清理本测试随机合成 actor 的键：

- 20 个并发相同请求只增加一次计数。
- 被限流请求重试不继续增加计数，新窗口可重新请求。
- 真实 TTL 到期后 DENIED 标记失效。
- Redis 连接停止时 fail-closed，返回 SERVICE_UNAVAILABLE。

2026-12-05 在隔离 Compose 网络的 Redis 7 上 3 项通过。未配置主机时测试跳过，不计作真实 Redis 验证。

`ReportMigrationMySQLIT.java` 在显式设置 `ZYHH_TEST_MYSQL_URL`（可选 USER/PASSWORD）后运行：从空库应用 V1–V14，真实写入三个报告 JSON 列、5,000 字符摘要，并插入同 report/attempt/resultVersion 但不同 revision 的两行结果。2026-12-05 在临时 MySQL 8 上 1 项通过，容器已删除。禁止把该测试指向真实业务库。

真实 MySQL 带旧数据 V9→V13 升级及当前验证记录见 `docs/quality/23-backend-reliability.md`；床位和护理任务的真实数据库并发场景仍可继续补充到本目录。
