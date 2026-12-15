# 报告内部接口

- `ReportCallbackController.java`：接收 `/internal/v1/ai/report-events`，要求内部服务令牌，通过事件 ID、报告坐标和结果版本去重后写入业务结果。
- `ReportFileController.java`：实现 `/internal/v1/ai/reports/{reportId}/input-revisions/{revision}/files/{fileId}/grant` 与 `/content`。授权即时签发，不写入作业或 URL；下载要求 `X-File-Grant`，返回 `X-File-Sha256` 和 `Cache-Control: no-store`。

controller 不直接访问 Mapper，也不允许浏览器会话替代内部服务认证。契约以 `contracts/internal/README.md` 为准。
