# 账号、角色与登录

负责账号、角色绑定和会话撤销；不授予默认临床全量权限。

入口分层：controller → application → domain；infrastructure 实现领域端口。跨模块仅通过 api。

| 子目录 | 职责 |
|---|---|
| api | 本模块公开的应用能力与只读视图 |
| controller | HTTP 路由、参数校验与 DTO 转换 |
| dto | 请求和响应结构，符合 contracts |
| application | 用例编排、授权、事务与幂等 |
| domain | 状态、规则和外部端口 |
| infrastructure | 持久化、查询与适配器 |

角色初始化不授予护理主管任务执行权限；V15 同步删除历史角色授权，避免服务重启后恢复旧权限。
