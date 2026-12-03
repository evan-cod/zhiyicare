# Nginx 配置计划

待实现：nginx.conf、conf.d/app.conf、snippets/sse.conf、snippets/security.conf。

- `/` 提供 Vue 静态文件并支持前端 history 路由；静态资源与 index.html 使用不同缓存策略。
- `/api/v1/` 代理 Java；不对公网暴露 `/internal/` 或 health。
- 流式 messages/stream 路由关闭代理缓冲和响应缓存；不压缩导致事件延迟；读取超时高于心跳间隔。
- 上传限制与应用单文件/总请求上限一致；多文件请求总限制必须单独配置，避免只调单文件阈值。
- 转发 requestId 和必要代理头；服务端只信任来自受控代理的转发头。
- 生产 TLS 与 Cookie Secure 配合；证书来自环境，不存仓库。
- 私有上传文件不设静态 alias；必须由 Java 授权下载。

验收不是只看 200：用浏览器确认首段数据及时出现、中文内容完整、长连接不被缓冲，以及断开能释放上游请求。
