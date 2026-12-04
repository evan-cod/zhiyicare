# Java 业务服务

单个 Spring Boot 应用，根包暂定 `com.hexiao.zhiyiyunhu`，用于公司名称对应的内部命名，不暗示公司域名。持久层使用 MyBatis-Plus，复杂查询可使用 XML Mapper。HTTP 契约见 contracts。

现有根文件：pom.xml（依赖、版本和打包）、Dockerfile（多阶段构建，Java 17 Jammy 运行镜像）、.dockerignore（排除本机构建输出、静态文件和本地环境配置）、src/main/java/.../ZhiyiYunhuApplication.java（启动）。Maven wrapper 尚未提供。Docker 验证记录见 docs/quality/04-docker-verification.md（仓库根目录下）。

## 分包规则

- modules：按业务能力分模块，各模块 API 是跨模块唯一入口。
- platform：认证、权限、Redis、文件存储、AI 客户端、日志和 Web 配置。
- shared：不含业务实体的基础类型。
- src/main/resources：配置、SQL Mapper 和日志模板；数据库迁移源在 database/mysql/migrations。
- src/test：单元、数据库集成、权限与内部接口测试。

不将数据库实体直接序列化给前端；禁止 controller 调 Mapper；所有敏感对象查找执行数据范围校验。业务和提交记录使用同一 MySQL 本地事务。

## 2026-12-04 无用代码清理

移除了未使用的 Lombok 依赖与注解处理器配置、11 个无用 import、2 个闲置日期格式常量，
以及无调用的 `ReportService.readMetrics` 和 `PageQuery.offset`。分页仍使用 MyBatis-Plus 的
`Page`，报告指标的有效反序列化仍在 `AiServiceReportSubmission`。

Spring/MyBatis 扫描注册、实体访问器、现有 HTTP 接口、数据库迁移及文件清理维护方法均保留。
在 `maven:3.9-eclipse-temurin-17` 容器的临时目录内运行 `mvn -B test package`，
143 个主代码文件编译成功、12 项单元测试通过，并成功生成 Spring Boot JAR。
此次未连接业务数据库、未运行 `HealthIT` 或替换正在运行的服务。
