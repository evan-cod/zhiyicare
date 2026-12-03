# AI 可调用业务工具

计划文件：registry.py（工具白名单与结构化参数）、authorization.py（传播授权委托）、dashboard.py、resident.py、care_plans.py、care_tasks.py（分别调用 BusinessQueryPort）。

模型只可选择注册工具；用户不能传任意方法、路径或 SQL。参数校验后仍由 Java 按当前权限过滤。工具输出限制条数、时间区间和字段，权限失败不能改用无授权服务身份重试。
