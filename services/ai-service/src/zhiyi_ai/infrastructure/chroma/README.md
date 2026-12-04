# AI 服务：infrastructure/chroma

`store.py` 连接 Chroma，按文档版本写入和检索向量，并清理已删除或退役版本的索引。

其他计划文件如下。

| 计划文件 | 职责 |
|---|---|
| `client.py` | 向量库连接与配置 |
| `vector_store.py` | 按版本索引/检索/下线 |
| `collection_registry.py` | 嵌入版本与维度 |
