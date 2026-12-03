# 入住转床与退住

拥有入住占用事务；调用 FacilityApi 检查可用性，ResidentApi 检查老人；处理计划和未完成任务必须显式编排。

入口分层：controller → application → domain；infrastructure 实现领域端口。跨模块仅通过 api。

| 子目录 | 职责 |
|---|---|
| api | 本模块公开的应用能力与只读视图 |
| controller | HTTP 路由、参数校验与 DTO 转换 |
| dto | 请求和响应结构，符合 contracts |
| application | 用例编排、授权、事务与幂等 |
| domain | 状态、规则和外部端口 |
| infrastructure | 持久化、查询与适配器 |
