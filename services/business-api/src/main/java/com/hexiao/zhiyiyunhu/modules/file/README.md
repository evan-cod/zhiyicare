# 私有文件与授权下载

保存原件与摘要，提供 FileAccessApi；存储适配器使用私有卷；不允许任意路径或 URL。

入口分层：controller → application → domain；infrastructure 实现领域端口。跨模块仅通过 api。

| 子目录 | 职责 |
|---|---|
| api | 本模块公开的应用能力与只读视图 |
| controller | HTTP 路由、参数校验与 DTO 转换 |
| dto | 请求和响应结构，符合 contracts |
| application | 用例编排、授权、事务与幂等 |
| domain | 状态、规则和外部端口 |
| infrastructure | 持久化、查询与适配器 |
