# 部署配置

阶段 1–4 已提供 Java 与 Vue Dockerfile、MySQL/Redis/Java/Nginx Compose。
隔离验证使用 `compose/docker-compose.verify.yml`，入口只绑定本机 18080，
独立项目名、网络和数据卷；操作见 `compose/README.md`，
实测范围见 `docs/quality/04-docker-verification.md`（仓库根目录下）。
AI 服务未实现，生产部署、备份恢复与完整阶段 7 验收仍未完成。

目标：Linux 单机 Docker Compose，nginx 唯一对外入口；Vue 构建产物、Java 和 Python 各自构建；MySQL、Redis、MongoDB、Chroma 使用明确版本及数据卷。

实施时选定并锁定兼容的 Java/Spring Boot、Python/FastAPI/LangGraph/LangChain、Node/Vue 及数据库版本。提交版本矩阵和锁文件，不使用 latest 浮动镜像标签。

| 子目录 | 内容 |
|---|---|
| compose | 本地与生产覆盖配置、网络、卷、健康检查 |
| nginx | 同源静态资源、API、SSE、上传限制、TLS |
| env | 环境变量名称与必填规则；不存真实凭据 |
| observability | 日志格式、轮转、基础指标和告警说明 |
| backup | 备份、校验、恢复和演练脚本计划 |

本地状态写 `.local/` 或 Docker volume，不能把数据目录放入 Git。密钥由部署环境注入，开发与生产分开。
