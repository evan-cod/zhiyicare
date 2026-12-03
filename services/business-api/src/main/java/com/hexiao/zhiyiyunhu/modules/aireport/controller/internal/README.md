# 报告内部回调

计划文件 ReportEventController.java：接收 `/internal/v1/ai/report-events`，通过平台签名校验与 IntegrationApi 收件箱去重，再调用报告应用层更新当前版本。不得在 controller 内直接写 Mapper，不得允许浏览器会话替代服务认证。
