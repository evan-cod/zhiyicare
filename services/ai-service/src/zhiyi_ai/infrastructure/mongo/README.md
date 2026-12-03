# AI 服务：infrastructure/mongo

当前目录为架构骨架；下列为待实现文件，不代表已有代码。

| 计划文件 | 职责 |
|---|---|
| `client.py` | 连接与生命周期 |
| `job_repository.py` | 条件原子更新和租约 |
| `conversation_repository.py` | 所有者隔离和消息 |
| `result_repository.py` | 结果版本写入 |
| `callback_repository.py` | 持久化发送状态 |
| `knowledge_repository.py` | 导入版本状态 |
| `indexes.py` | 加载版本化索引 |

补充计划文件 `chat_request_repository.py`：独立请求幂等记录、会话占用、续租和恢复。
