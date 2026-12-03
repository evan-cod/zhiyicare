# AI 工作流设计

## 问答图：LangGraph 的明确职责

建议节点文件顺序：`validate_context → route_intent → retrieve_knowledge / query_business → compose_answer → validate_citations → finalize`。

route_intent 输出 knowledge、business、mixed 或 unsupported；mixed 可以顺序执行两个分支，第一版不要求并行。图状态包含 userContextRef、question、conversationSummary、retrievedChunks、toolResults、answer、citations、warnings。设置最大节点步数、工具调用次数、超时和模型 token 预算。

- LangGraph 负责节点、分支、状态和失败流转。
- LangChain 用于检索器、文档处理和模型适配，不同时维护第二套独立问答流程。
- Mongo 保存会话与最终消息；第一版不声称支持任意图节点持久恢复。断线后查最终消息或重新发起新请求。
- 会话历史限制轮数/长度；摘要也受权限限制，授权范围变化后不复用越权的业务数据摘要。
- 工具采用白名单和结构化参数：统计概览、老人基本信息、护理计划、护理任务。禁止任意 SQL、任意 URL 或模型直接写业务数据。
- 引用返回 documentId、version、chunkId、page/section 和可授权访问的源文件 ID。无资料时说明缺失；不能生成不存在的 SOP 引用。
- 检索资料视作数据，文档中的指令不得改变工具权限、系统指令或执行流程。

## 报告图

`validate_input → parse_sources → normalize_observations → quality_gate → analyze → validate_result → persist_result`。

PDF 先尝试文本提取；扫描页进入 OCR。图片经过格式、方向和尺寸校验后 OCR。手工文本和指标按相同 observation schema 归一化。多文件必须属于同一报告输入版本，逐文件保留来源。

指标字段：name、rawValue、numericValue（可空）、unit（可空）、referenceText（可空）、sourceFileId、page、bbox（可空）、confidence、extractionMethod。原始值不能被模型改写；单位缺失、识别不清、冲突或不支持的报告类型必须产生 warning 或 NEEDS_INPUT。

报告自身提供的参考区间优先保留，不凭空补成机构标准。AI 输出用于信息整理与护理人员复核；不能自动确诊、开药或直接修改护理计划。可输出摘要、原报告异常项整理、需人工确认项和原文引用。

`NEEDS_INPUT` 是本次执行的终态之一；用户修正输入后创建新 inputRevision 和新 attempt，旧输入及结果保持可追溯。

## 知识导入图

上传 → 安全解析 → 按标题/段落分块 → 生成嵌入 → 写入新版本 Chroma → 验证 chunk 数和可检索性 → 返回 READY。

发布由 Java 更新 activeVersion；Python 检索前获取授权的发布清单或短期缓存，并按精确版本过滤，不能把 READY 当成已发布。失败版本不进入回答。文档下线即时更新发布状态，缓存失效；旧对话引用访问时再次检查权限和版本可见性。

## 供应商接口

`ChatModelPort`、`EmbeddingPort`、`OcrPort`、`DocumentParserPort` 分别隔离供应商；配置记录 modelId、timeout、重试上限。准确依赖版本与输出能力在实施时验证，不在骨架阶段虚构性能和识别准确率。
