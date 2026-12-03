# 运行资源

当前目录为架构骨架；下列为待实现文件，不代表已有代码。

| 计划文件 | 职责 |
|---|---|
| `application.yml` | 非敏感默认配置 |
| `application-local.yml` | 本地配置与环境变量引用 |
| `application-prod.yml` | 生产配置与安全默认 |
| `logback-spring.xml` | 结构化日志与脱敏 |

不创建带真实凭据的配置；不在本目录维护第二套迁移。
