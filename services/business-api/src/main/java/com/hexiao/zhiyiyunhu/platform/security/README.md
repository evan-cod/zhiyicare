# 平台能力：security

| 文件 | 职责 |
|---|---|
| `SecurityConfiguration.java` | 会话 Cookie、CSRF、公开/内部端点规则和过滤器顺序 |
| `AuthUser.java` / `CurrentUserProvider.java` | 当前登录主体与角色权限 |
| `PermissionChecker.java` | 控制器统一权限检查和当前用户视图 |
| `SecurityBeans.java` | 密码编码、会话与安全相关 Bean |
| `ServiceTokenFilter.java` | 所有 `/internal/**` 的 `X-Service-Token` 常量时间校验，空配置或错误令牌均拒绝 |

内部服务令牌不代替文件版本授权；Python 仍需按知识/报告不可变坐标获取 grant。老人数据范围由 resident application API 与各业务服务执行，不在本包建立可绕过的全局白名单。
