# AI 会话授权与流代理

不在 MySQL 复制会话消息；Java 提供鉴权、只读工具和 SSE 代理，消息归 Mongo。

入口分层：controller → application → domain；infrastructure 实现领域端口。跨模块仅通过 api。

| 子目录 | 职责 |
|---|---|
| api | 本模块公开的应用能力与只读视图 |
| controller | HTTP 路由、参数校验与 DTO 转换 |
| dto | 请求和响应结构，符合 contracts |
| application | 用例编排、授权、事务与幂等 |
| domain | 状态、规则和外部端口 |
| infrastructure | 持久化、查询与适配器 |
