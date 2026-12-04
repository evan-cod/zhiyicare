# AI 服务：core

`settings.py` 已实现环境配置验证，仅声明当前运行路径会读取的配置。启动地址、端口由 uvicorn 参数指定；问答阈值和次数限制在 `graphs/chat/policies.py`。

下列为待实现文件，不代表已有代码。

| 计划文件 | 职责 |
|---|---|
| `errors.py` | 稳定错误分类 |
| `security.py` | 服务认证、签名和授权 |
| `logging.py` | 脱敏 JSON 日志 |
| `lifespan.py` | 启动/停止客户端、扫描器与执行器 |
