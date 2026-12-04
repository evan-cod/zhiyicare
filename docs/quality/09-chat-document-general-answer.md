# 文档优先与通用知识回答验证（2026-12-03）

## 范围

护理知识问答先检索已发布文档，结合模型通用知识回答；无匹配仍回答。没有扩大业务数据权限或自动医疗决策范围。
契约新增可选 answerSource、retrievalStatus、warnings、citation.sourceIndex；Mongo 保存，Java 历史接口透传，SSE done 同步返回。
无需数据库迁移。旧消息缺失来源时显示历史来源未记录，不伪装为通用回答。

## 实现

- Python `graphs/chat`：空检索回退、检索故障明确提示、业务事实缺失不猜测、文档和通用知识分开表达、清除无对应来源的引用编号。
- `application/chat_service.py` 与 `api/routes/chat.py`：保存和返回来源元数据，引用编号保持原始顺序。
- Java `ChatDtos` 和 `ChatService`：兼容旧消息并透传字段；现有权限检查不变。
- Vue 工作台：来源标签、正文编号悬浮提示、可展开文档标题/版本/章节/完整检索片段；使用 reactive 保存流式助手消息，事件更新能及时触发视图。
- Markdown 渲染先清洗 HTML，再用 DOM 文本节点插入来源提示，文档元数据不作为 HTML 执行。
- 真实模型验证发现原有 1200 token 上限截断长回答，默认提高至 4096，达到上限时显示并保存警告，done.finishReason 为 length。

## 已运行验证

- 新增 Python unittest 10 项通过：空库、低分过滤、检索故障、有效/无效编号、业务缺失、混合问题、未使用候选文档、SSE/历史元数据一致、长度截断。
- Vitest 引用展示及 HTML 安全测试 3 项通过。
- Docker Java 构建内执行 7 项单测通过；前端 vue-tsc 与 Vite 构建通过。
- 重建并更新 business-api、ai-service、web；各服务健康。
- 原 Chrome 护理员页面：来源标签正常；正文编号含原文提示；点击来源展开真实文档片段；刷新后来源与内容保留。
- 真实模型，经浏览器同源入口与 Java 鉴权：交班问题得到 DOCUMENT / MATCHED，正文有 4 个有效文档片段来源，包含独立“通用知识补充”段落，结束原因为 stop，无 warnings；历史接口与 SSE 元数据一致。
- 真实模型空文档路径：仅在独立验证进程模拟空发布列表，不改动实际知识库，得到 GENERAL / EMPTY，非空回答，无 citation，正常 stop。
- 通用活动组织问题在真实知识库中仍可能检索到辅助片段：一次为 GENERAL / MATCHED（未引用候选），另一次引用辅助片段成为 DOCUMENT / MATCHED。来源由本次实际引用决定，不以测试问题名称推断。
- `python3 tools/ops/verify-docker.py check` 通过：三角色、数据范围、已存档案、已完成任务、首页接口。
- `git diff --check` 通过。

## 验证边界

引用编号校验能保证指向本次检索片段，不等于自动完成逐句医学事实或引用语义审核。
无文档真实模型验证采用模拟空发布列表；未为测试下线现有知识库。
现有领域范围拒答保留；不开放任意领域闲聊。模型生成质量仍有波动。
构建存在包体积警告；Chroma 存在既有 telemetry 参数警告，本次实际检索成功。
