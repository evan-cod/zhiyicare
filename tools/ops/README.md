# 运维工具

- `docker-verify.sh`：固定项目名、配置文件和本地凭据路径，操作隔离验证环境。
- `verify-docker.py`：对本机 18080 入口携带浏览器 Origin 进行合成业务链路验收；`seed` 创建测试数据，`check` 验证重建后数据与登录。

验证环境操作说明见 `deploy/compose/README.md`。

以下是待实现文件或场景，当前未运行。

- `reconcile-reports.*`：仅对账和受控补偿，不重新分析已成功报告。
- `reindex-knowledge.*`：按版本重建向量。
- `verify-backup.*`：备份摘要、文件引用和恢复记录。
