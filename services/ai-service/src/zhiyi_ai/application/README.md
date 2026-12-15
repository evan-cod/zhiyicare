# AI 服务：application

| 文件 | 职责 |
|---|---|
| `dependencies.py` | 进程级依赖容器、Mongo/Java/模型/解析器/OCR 装配 |
| `chat_service.py` | 会话与请求幂等、持久租约、fencing、心跳、流式问答和终态消息投影 |
| `chat_recovery.py` | 过期请求标记 INTERRUPTED，补建可恢复的最终消息，不调用模型或回放 token |
| `knowledge_ingest.py` | 从 Java 领取索引计划，读取版本化原件，分块、嵌入、Chroma 对账与状态回报 |
| `report_jobs.py` | 报告受理幂等、原子领取、心跳、错误分类、终态 CAS、结果和回调投影 |
| `report_recovery.py` | 活动作业到期接管、最后租约失败处理和终态投影补偿 |
| `report_sources.py` | 下载当前不可变附件，编排 PDF/DOCX/图片解析，生成来源引用和质量门 |

聊天和报告的权威终态分别保存在 `chat_requests` 与 `ai_jobs` 单文档中；消息、报告结果和回调投递是可幂等重建的投影。Python 不直连 MySQL。
