# 静态资源说明

前端构建产物在 `services/business-api/src/main/resources/static/`，由 `SpaWebConfiguration` 提供。
生产环境由 Nginx 直接提供静态文件并反代 `/api`，Java 内嵌静态资源仅用于本地演示与端到端验证。
构建方式：在 `apps/admin-web` 执行 `npm run build`，将 `dist/` 内容复制到该目录。
