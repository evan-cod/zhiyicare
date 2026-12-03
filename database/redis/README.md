# Redis 键和生命周期

| 键前缀 | 内容 | 有效期/失效 |
|---|---|---|
| zyyh:session:{sessionId} | 服务端登录会话 | 到期、退出、账号停用或凭据重置 |
| zyyh:dashboard:{scopeHash}:{metric} | 脱敏聚合统计 | 建议 30–60 秒抖动，事务提交后失效 |
| zyyh:lock:care-task:create:{residentId} | 随机 owner token | 有限租期、安全续租、比较 token 释放 |
| zyyh:ratelimit:{actor}:{operation} | 请求限流计数 | 对应窗口 |
| zyyh:ai-progress:{reportId}:{attempt} | 短期作业状态镜像 | 秒级；终态/回调即失效，非事实来源 |

不得缓存裸密码、完整报告、未脱敏聊天和无限期权限副本。权限缓存变更时递增 scopeVersion；同一统计缓存键必须带授权范围。
