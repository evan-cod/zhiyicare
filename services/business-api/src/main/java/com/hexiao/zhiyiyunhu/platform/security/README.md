# 平台能力：security

当前目录为架构骨架；下列为待实现文件，不代表已有代码。

| 计划文件 | 职责 |
|---|---|
| `SecurityConfiguration.java` | 会话 Cookie、CSRF、端点安全 |
| `CurrentUser.java` | 当前登录主体 |
| `DataScopeService.java` | 当前角色与老人范围 |
| `InternalServiceAuthFilter.java` | 服务身份认证 |
| `DelegationTokenService.java` | 短时受限用户/作业授权 |
| `CallbackSignatureVerifier.java` | 签名、防重放和密钥轮换 |
