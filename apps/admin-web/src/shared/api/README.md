# 前端基础：shared/api

| 文件 | 职责 |
| --- | --- |
| [http.ts](http.ts) | 同源 HTTP 请求、会话、CSRF 和错误处理 |
| [careTasks.ts](careTasks.ts) | 跨页面复用的护理任务请求和类型，含既有记录更正接口适配 |
| [residents.ts](residents.ts) | 跨页面复用的老人档案请求和类型 |

分页响应共用 [PageResult](../types/index.ts)。
