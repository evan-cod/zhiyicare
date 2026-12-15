# Java 业务模块

- `identity`：账号、角色与登录。负责账号、角色绑定和会话撤销；不授予默认临床全量权限。
- `resident`：老人档案与护理员分配。档案和分配是其他模块授权的依据；通过 ResidentAccessApi 暴露范围检查。
- `assessment`：入住评估。模板版本不可变；先用人工确认的规则，不虚构评估分值算法。
- `facility`：楼栋房间与床位。维护床位物理结构和启停用；当前占用由 admission 维护，组合状态由应用查询汇总。
- `admission`：入住转床与退住。拥有入住占用事务；调用 FacilityApi 检查可用性，ResidentAccessApi 锁定档案；要求归档 ACTIVE 计划并完成/取消开放任务后才能退住。
- `careplan`：护理项目与计划。管理计划版本及发布，供 CarePlanApi 返回可生成任务的不可变计划快照。
- `caretask`：护理任务生成与执行。按老人锁、事务、唯一业务键三者配合；执行权限需同时校验老人范围和责任人。
- `dashboard`：首页统计。只读聚合和权限范围缓存，不建立 DashboardSnapshot 业务表；使用查询投影。
- `file`：私有文件与授权下载。保存原件与摘要，提供 FileAccessApi；存储适配器使用私有卷；不允许任意路径或 URL。
- `aireport`：报告业务流程与审核。报告归属、输入版本、审核及执行状态投影；通过 IntegrationApi 登记提交，通过 FileAccessApi 校验文件。
- `aichat`：AI 会话授权与流代理。不在 MySQL 复制会话消息；Java 提供鉴权、只读工具和 SSE 代理，消息归 Mongo。
- `knowledge`：护理知识文档发布。文件、导入、版本和发布状态；导入 READY 与已发布必须区分。
- `audit`：操作审计。追加式脱敏审计；不记录健康报告原文、密码和令牌。
- `integration`：幂等与服务间可靠交互。提供提交 outbox、回调 inbox、对账和重复请求登记；协调层注册业务处理器，避免循环依赖。

跨模块依赖规则：identity、resident、facility、file 提供基础能力；assessment/admission/careplan 依赖基础能力；caretask 依赖 resident/careplan；aireport/knowledge/aichat 通过 api 使用基础能力。dashboard 只依赖各模块只读查询接口。audit 与 integration 提供通用端口，不反向静态依赖具体业务模块；模块注册处理器实现，避免回调路由循环。
