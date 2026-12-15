# 平台能力：redis

| 文件 | 职责 |
|---|---|
| `ResidentTaskLock.java` | 带 owner token 的老人任务锁和安全释放 |
| `ScopedCache.java` | 按角色/数据范围分键的缓存、TTL 抖动与失效 |
| `CacheInvalidationEvent.java` / `CacheInvalidationListener.java` | 事务后缓存失效通知 |
| `RateLimitProperties.java` | AI 问答限流开关、窗口和最大请求数 |
| `RateLimiter.java` | Redis Lua 原子固定窗口、clientRequestId 去重、Retry-After 信息和故障关闭 |

限流的 ALLOWED/DENIED 标记与窗口计数由同一 Lua 脚本更新；恢复 GET 不进入限流。真实 Redis 并发、TTL 和停止连接测试见 `src/test/.../integration/RateLimiterRedisIT.java`。
