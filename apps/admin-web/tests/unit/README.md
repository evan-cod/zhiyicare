# 前端测试：unit

已实现 `router.test.mjs`：用实际路由和账号 store 验证三角色首页、管理员
无权页面回退、匿名跳转及首页权限异常时中止导航。运行：
`node --test tests/unit/router.test.mjs`（在 apps/admin-web 下）。

当前目录为架构骨架；下列为待实现文件，不代表已有代码。

| 计划文件 | 职责 |
|---|---|
| `sse-parser.spec.ts` | 拆包、中文跨块、多行和终态 |
| `report-progress.spec.ts` | 轮询取消和重试 |
