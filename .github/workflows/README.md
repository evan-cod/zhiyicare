# 自动检查

仓库按变动路径选择工作流。推送到 `main` 或发起拉取请求时，GitHub Actions 运行对应检查。

| 工作流 | 触发范围 | 验证内容 |
| --- | --- | --- |
| [web.yml](web.yml) | `apps/admin-web/` 或该工作流 | 安装锁定依赖，检查格式、静态规则与类型，运行单元测试、路由测试和生产构建 |
| [backend.yml](backend.yml) | `services/business-api/`、`services/ai-service/`、`contracts/`、`tools/ops/`、`deploy/` 或该工作流 | Java 单元测试及 Redis、MySQL 集成测试，Python 单元测试及 MongoDB 恢复测试，运维脚本测试 |

测试使用临时数据库和合成数据，不需要接入真实模型。仅修改仓库首页或截图不会触发这两条工作流。当前工作流不发布镜像，也不部署线上环境。核对结果时请查看[运行记录](https://github.com/evan-cod/zhiyicare/actions)中的提交编号。
