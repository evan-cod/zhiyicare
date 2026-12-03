# Vue 管理端

已实现 Vue 3 + TypeScript + Vite + Element Plus + ECharts 管理端，版本以 package-lock.json 为准。根文件 package.json、vite.config.ts、tsconfig.json、index.html 负责依赖、构建与入口；Dockerfile 负责多阶段构建，nginx.conf 提供同源静态页面与 Java API 代理，.dockerignore 排除本机 node_modules、dist 和环境文件。

采用按业务 feature 聚合页面、局部组件、API 和类型的结构。通用 UI 放 shared；业务页面不能相互深层导入私有文件。服务器是权限最终来源，路由和按钮守卫仅改善体验。

统一访问同源 `/api/v1`，使用服务端会话 Cookie 与 CSRF。流式提问使用 fetch reader，处理 UTF-8 分块、事件边界、取消和断线查询，不直接访问 Python。
