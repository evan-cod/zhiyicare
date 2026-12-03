# CI 工作流计划

当前没有自动运行的 workflow。未来文件：java.yml、python.yml、web.yml、contracts.yml、integration.yml、images.yml。

PR 基础检查包含格式/静态检查、相关单元测试、契约校验、迁移打包和前端构建；集成测试使用临时数据库与合成数据，默认不调用收费模型。模型真实调用测试手动触发并有预算和凭据隔离。

镜像构建与部署分开；PR 不自动部署生产。测试结果与 commit 对应，禁止沿用旧代码的测试结论。
