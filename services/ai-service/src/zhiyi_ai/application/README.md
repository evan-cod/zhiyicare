# AI 服务：application

`chat_service.py` 实现会话权限、历史与请求去重。

`knowledge_ingest.py` 负责从 Java 读取索引计划，完成分块、嵌入、Chroma 对账及状态回报。

其他计划文件如下。

| 计划文件 | 职责 |
|---|---|
| `report_service.py` | 受理和作业查询 |
| `result_service.py` | 结果版本和幂等写入 |
