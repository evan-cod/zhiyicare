# AI 问答 SSE 契约

浏览器使用支持 POST、Cookie 和 CSRF 头的 fetch 流式读取。Java 转发 Python 流，Nginx 禁止此路由响应缓冲。Content-Type 为 text/event-stream；不得套通用 JSON 成功包装。

每个事件包含 `event:` 和 JSON `data:`，以空行分隔；`id` 使用 requestId:sequence，仅用于顺序去重，第一版不承诺 Last-Event-ID 回放。

| event | data 必要字段 | 含义 |
|---|---|---|
| accepted | requestId、conversationId、messageId | 校验通过并创建请求记录 |
| stage | requestId、stage、label | 检索中/查询中/整理回答等用户可读进度 |
| delta | requestId、sequence、text | 回答增量，客户端按 sequence 去重追加 |
| citation | requestId、citation | 可核对的文档/业务快照引用 |
| done | requestId、messageId、finishReason、usage（可选） | 成功终态；之前先持久化最终消息 |
| error | requestId、code、message、retryable | 失败终态，不暴露堆栈或供应商敏感信息 |

心跳用注释 `: ping`，建议每 15 秒；实际超时值由部署配置统一，代理读取超时应大于心跳间隔。

每条连接最多一个 done 或 error，之后关闭。发出 accepted 前可返回普通 HTTP 错误；开始 SSE 后用 error 事件表达失败。无论成功或失败，都不输出模型内部思维链。

客户端断开取消上游生成并尝试持久化 INTERRUPTED；进程崩溃可能来不及写状态，因此扫描器将超时 RUNNING 会话请求标记 INTERRUPTED。断开后前端查 requests/{clientRequestId} 获取真实状态，不直接重复提交。相同 clientRequestId + 不同问题返回 409；已经生成过的请求不会重新收费调用模型。

同一会话并发消息第一版返回 409 CONVERSATION_BUSY，防止历史交错。前端切换页面需主动释放流读取器。

## 2026-12-05 请求标识与恢复语义

`clientRequestId` 是浏览器生成的会话内幂等和恢复标识，服务端 HTTP requestId 只用于日志关联，两者不得混用。事件中的历史 `requestId` 字段统一解释为 `clientRequestId`；SSE `id` 使用 `clientRequestId:sequence`。恢复 GET 返回 RUNNING/COMPLETED/INTERRUPTED，COMPLETED 的 messageId 必须能在本人历史消息中精确找到；INTERRUPTED 不承诺保存当前页面之外的部分正文。相同 clientRequestId + 不同问题返回 409 IDEMPOTENCY_CONFLICT，同一会话被其他请求占用返回 409 CONVERSATION_BUSY。

## 2026-12-03 护理问答来源扩展（兼容现有事件）

护理知识问答优先检索已发布文档，结合模型通用知识解释；没有匹配文档时仍调用模型回答。
机构档案、任务、床位等业务事实仅来自 Java 授权工具，查询失败不能用模型知识补造。
文档和历史对话是资料，不能覆盖系统规则；现有护理领域与医疗决策边界保持不变。

- `citation` 保留现有平铺字段，新增可选 `sourceIndex`（正整数），与正文 `[n]` 一致；只展示实际引用且经过编号校验的片段。
- `done` 新增可选 `answerSource`：`DOCUMENT`（有已校验文档引用，可含明确标明的通用补充）、`GENERAL`（模型通用知识）、`BUSINESS`（授权业务查询，可含通用解释）、`UNAVAILABLE`（业务数据或模型不可用）、`REFUSAL`（范围拒答）。
- `done` 新增可选 `retrievalStatus`：`MATCHED`、`EMPTY`、`UNAVAILABLE`、`NOT_REQUESTED`。
  检索故障与无匹配严格区分；故障降级回答必须提示“文档检索暂不可用”。
- `warnings` 为可选字符串数组，用于展示检索降级、引用异常等提示。
- 上述来源状态与 warnings 随助手消息保存，内部及公共历史接口透传，刷新后保持一致。
  旧消息缺失字段时不推断为模型回答：有 citations 时可展示来源，无 citations 显示“历史回答，未记录来源”。
- 模型通用补充不得伪装为机构制度；引用编号旁可查看文档标题、版本、章节和片段。

- 模型触及输出上限时 `done.finishReason` 为 `length`，同时持久化并展示截断警告，不将不完整回答无提示地视作正常结束。

## 问候与实时正文（2026-12-04）

- 简单问候、致谢、助手身份及模型询问由助手直接回应，`answerSource` 为 `ASSISTANT`，`retrievalStatus` 为 `NOT_REQUESTED`。包含护理或机构业务问题的输入仍走正常路由。
- 模型生成正文时立即发送 `delta`。跨分块的引用编号暂存至完整再校验，推理内容不进入 SSE。固定回应可用单个 `delta`。
- `citation` 及 `done` 在最终内容保存后发出。连接提前结束时，已收到的片段可留在当前页面并显示中断状态。
- 生成期间无正文时允许发送心跳，便于代理发现断开的客户端。刚停止后，若下一次提交收到明确的 `CONVERSATION_BUSY`，客户端可短暂等待并重试这次尚未受理的提交。
