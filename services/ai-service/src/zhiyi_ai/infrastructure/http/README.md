# AI 服务：infrastructure/http

`java_client.py` 是 Java 固定内部路径的 HTTP 适配器：

- 业务工具只读取 Java 授权后的最小字段，不直连 MySQL。
- 知识和报告原件分别按不可变版本坐标即时申请 `X-File-Grant`，令牌只存于内存和请求头，不进入 URL、日志或持久作业。
- 下载禁用重定向，使用流式大小上限，并核对描述符、`X-File-Sha256`、实际字节数和实际 SHA-256。
- 网络、超时和 5xx 归为 `JavaUnavailable`；确定性 4xx、重定向和完整性失败归为 `JavaRejected`，不做盲目重试。
- 报告回调使用固定 Java 地址，调用方不能指定任意 URL。
