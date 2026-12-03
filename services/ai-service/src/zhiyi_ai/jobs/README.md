# AI 服务：jobs

当前目录为架构骨架；下列为待实现文件，不代表已有代码。

| 计划文件 | 职责 |
|---|---|
| `runner.py` | 统一领取、续租、取消和执行 |
| `dispatcher.py` | BackgroundTasks 触发器 |
| `recovery.py` | 排队/过期租约/中断请求恢复 |
| `leases.py` | 原子领取和 fencing token |
| `progress.py` | 阶段状态持久化 |
| `limits.py` | 并发与资源配额 |
