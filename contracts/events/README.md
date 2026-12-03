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
