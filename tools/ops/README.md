# 运维工具

- `docker-verify.sh`：固定项目名、配置文件和本地凭据路径，操作隔离验证环境。
- `verify-docker.py`：携带浏览器 Origin 验收三角色、数据范围、任务、系统统计和审计；`seed` 创建合成数据，`check` 验证权限。默认指向 `127.0.0.1:18080`，可用 `ZYHH_VERIFY_BASE` 和 `ZYHH_VERIFY_STATE` 指定临时入口与状态文件。
- `seed-demo.py`：直接向隔离验证库写入一套合成演示数据（16 位老人、两栋楼床位与入住、护理计划与近两周任务记录、各状态报告、知识库与对话），供界面展示；`--check` 只统计行数，`--emit-sql` 只生成 SQL 文件。
- `tests/test_seed_demo.py`：使用模拟数据库验证演示数据重复写入保护、部分初始化保护、首次写入与只读/导出入口；运行 `python3 -m unittest discover -s tools/ops/tests -v`。

普通执行 `seed-demo.py` 时，只要演示档案范围内已有记录，就会在生成 SQL 前退出，避免无唯一键的分配、任务明细和审核记录重复追加。这个检查不清理已有记录，也不自动补齐部分初始化。`--reset` 是显式破坏性开发命令，只适用于可整体重建的隔离验证库。

验证环境操作说明见 `deploy/compose/README.md`。

以下是待实现文件或场景，当前未运行。

- `reconcile-reports.*`：仅对账和受控补偿，不重新分析已成功报告。
- `reindex-knowledge.*`：按版本重建向量。
- `verify-backup.*`：备份摘要、文件引用和恢复记录。
