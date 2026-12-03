# AI 链路验证记录

2026-12-03，沙箱（Linux aarch64）：MySQL 8.0.40、Redis 7.2.5、MongoDB 7.0.14、JDK 17、Python 3.10。
模型：阿里云百炼 OpenAI 兼容端点，对话 `qwen4-max`，向量 `text-embedding-v4`（1024 维）。

## 实测通过

| 场景 | 结果 |
|---|---|
| AI 服务健康（Mongo/Chroma/模型） | UP |
| 服务令牌校验：无 token 调用内部接口 | 403 |
| 10 份合成 SOP 导入 → 分块 → 嵌入 → 写 Chroma | 全部 READY，chunk 数正确 |
| 导入校验：向量数须与 chunk 数一致 | 不一致即报失败，不发布 |
| 发布后才可检索 | 未发布版本检索不到 |
| 知识问答「噎食怎么处理」 | 检索命中《噎食急救》，回答 653 字，5 条引用 |
| 引用可回查 | 引用含文档名、版本、章节与原文片段 |
| 业务问答「今天还有多少任务没完成」 | 意图判为 business，真实调用 `care_tasks_today` |
| 意图路由 4 类 | knowledge / business / unsupported 判定正确 |
| 报告分析（真实 AI） | SUCCEEDED，摘要与异常项写入，回调 Java 后进入待审核 |
| 报告审核确认 | CONFIRMED，未生成护理计划 |
| 护理员问未分配老人 | 不泄露姓名，回复「现有资料中找不到」 |
| 护理员看不到主管的会话 | 会话列表隔离 |
| 管理员无 AI 入口，直接访问被拦截 | 重定向 /system |
| Markdown 渲染 | 标题 6 处、加粗 17 处，无裸露 `##` |

单元测试：Java 7 项、Python 14 项（分块、意图归一、SSE 编码）。

## 发现并修复的缺陷

1. **Java HttpClient 默认 HTTP/2 升级**：uvicorn 返回纯文本 `Invalid HTTP request received`，
   Java 解析 JSON 失败。强制 `HTTP_1_1`。
2. **会话标识两侧不一致**：Java 用自增 ID、Python 用 uuid，导致「会话不存在」。
   改为 Java 生成 ID 并下发给 Python。
3. **LangGraph state 有必填字段**：`_coerce_state` 阶段抛 TypeError。state 字段全部给默认值。
4. **图节点返回子集 + `isinstance` 判断失败**：`final_state` 恒为 None，触发 AssertionError。
   改用 `stream_mode="values"` 取合并后的完整状态。
5. **`emitted` 变量未初始化**：流式输出中途 UnboundLocalError，回答只到第一个 delta。
6. **Mongo 用同步客户端却 await**：所有写操作抛 `UpdateResult can't be used in 'await'`。
   换成 `AsyncMongoClient`，并统一 `to_list()` 读游标。
7. **意图提示词过弱**：「王大山老人的护理等级」被判为 knowledge，「今天天气」也被判为 knowledge。
   补充判据与关键词兜底。
8. **`needsInput` 语义被模型扩大**：把「缺少参考区间」也算作读不出内容，导致有效报告被判 NEEDS_INPUT。
   收紧提示词：needsInput 只表示「AI 无法读取」。
9. **前端裸 Markdown**：回答里的 `##`、`**` 原样显示。接入 marked + DOMPurify 渲染。

## 未实现

- OCR：PDF/图片附件只登记不解析，会明确返回 NEEDS_INPUT，不编造内容。
- SSE 断线后 `GET /requests/{clientRequestId}` 恢复查询接口（Python 侧已有请求记录，Java 侧未暴露）。
- 知识文档的文件型导入（仅支持粘贴纯文本）。
- 多轮历史的摘要压缩。
