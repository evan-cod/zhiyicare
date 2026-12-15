# Java 业务服务

单个 Spring Boot 应用，根包 `com.hexiao.zhiyiyunhu`。持久层使用 MyBatis-Plus，数据库由 Flyway 按版本迁移；HTTP 契约见仓库根目录 `contracts`。

现有根文件：`pom.xml`（依赖、Java 17 和打包）、`Dockerfile`（多阶段构建）、`.dockerignore`、`src/main/java/.../ZhiyiYunhuApplication.java`（启动）。Maven wrapper 尚未提供。

## 分包规则

- `modules`：按业务能力分模块，各模块 `api` 是跨模块入口，不跨模块访问 Mapper。
- `platform`：认证、权限、Redis、限流、文件存储、AI 客户端和 Web 配置。
- `shared`：不含业务实体的基础类型。
- `src/main/resources`：配置、SQL Mapper、日志模板和 `db/migration` 下已应用的 V1–V16 迁移。
- `src/test`：单元、真实 Redis 集成、权限与内部接口测试。

不将数据库实体直接序列化给前端；禁止 controller 调 Mapper；敏感对象查找执行数据范围校验。业务和 outbox 记录使用同一 MySQL 本地事务，事务外执行 AI HTTP。

## 2026-12-15 工作台安全更新

逾期任务、分配撤销即时生效、任务与退住操作审计和系统聚合接口已接入。护理任务列表按页批量加载老人/项目/责任人名称，避免逐行读取和跨模块 Mapper 依赖。V15 移除主管任务执行权限并增加逾期索引，V16 增加退住开放任务查询索引。退住前要求归档 ACTIVE 计划、完成或取消开放任务；计划发布、任务生成与退住通过老人行锁串行；护理项目状态通过排序行锁与计划发布/任务生成互斥，活动计划引用中的项目不能停用。护理计划读模型批量组装，PATCH 草稿必须提供乐观锁 version。Java 共 133 项单元测试通过；空库完整验收、角色范围和审计查询见 `docs/quality/24-workbench.md`。

## 2026-12-05 可靠性更新

- 报告结果按 `reportId + inputRevision + attempt + resultVersion` 隔离；审核还绑定报告乐观锁版本。
- Java 只提交附件描述符。Python 按报告/修订/附件即时申请短期 HMAC `X-File-Grant`，授权还绑定 `attempt + idempotencyKey + sha256`；通用裸 fileId 内部下载已移除。
- outbox 使用持久租约和 fencing，报告主动对账只采用当前坐标的远端状态；成功回调必须通过附件来源完整性与摘要质量门。
- 知识版本化原件下载、追加审计、当前有效护理分配日期边界和 AI 问答 Redis 原子限流已接入。
- `ZYHH_FILE_GRANT_SECRET` 必须显式配置且至少 32 个字符，Compose 不再提供公开默认密钥。

实际验证：164 个 Java 主代码文件可编译，全量 112 项测试通过；真实 Redis 3 项、MySQL 报告迁移/持久化 1 项集成测试通过。详细范围及未覆盖项见 `docs/quality/23-backend-reliability.md`。

## 2026-12-04 无用代码清理

移除了未使用的 Lombok 依赖、闲置 import/常量和无调用辅助方法。Spring/MyBatis 扫描注册、实体访问器、HTTP 接口、数据库迁移及文件清理维护方法保留。当时的 143 文件、12 项测试记录是历史基线，不代表当前数量。
