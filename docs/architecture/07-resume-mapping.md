# 简历能力与工程落点

此表用于保证设计覆盖简历，不证明实际实现、性能或上线经历。

| 简历描述 | 文件架构落点 | 后续必须展示的证据 |
|---|---|---|
| Spring Boot + MyBatis-Plus 管理业务 | business-api/modules 下 resident/admission/careplan/caretask | 数据库迁移、真实流程与权限测试 |
| REST 串联 Java/Python | contracts/internal + platform/ai + ai-service/api | 双向契约测试与失败处理 |
| LangChain + Chroma + Mongo 多轮问答 | graphs/chat、retrieval、infrastructure/mongo、infrastructure/chroma | 有来源的回答、历史隔离与无结果处理 |
| LangGraph | graphs/chat、graphs/report、graphs/knowledge | 节点/分支可追踪，异常与拒答路径 |
| Redis 首页缓存和按老人分布式锁 | dashboard、caretask、platform/redis | 缓存范围隔离、并发防重与锁过期测试 |
| BackgroundTasks、轮询和回写 | jobs、callbacks、aireport、integration | 重启恢复、重复/乱序回调和提交响应丢失测试 |
| Vue、Element Plus、ECharts、SSE | admin-web/features + shared/stream + Nginx | 页面联通、取消/断线状态与首段数据实时展示 |
| Compose、持久化、日志 | deploy + docs/operations | 重建后数据保留、备份恢复和脱敏日志检查 |

不要在简历中新增未经测试的并发量、准确率、响应时间、上线规模或生产稳定性结论。
