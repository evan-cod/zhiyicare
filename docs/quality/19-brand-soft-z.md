# A「柔弧 Z」品牌图标（2026-12-04）

用户从四款参考图中选择 A。共享 `apps/admin-web/src/ui/components/BrandMark.vue` 使用选定图形的原始路径、100 × 100 viewBox、16 单位圆角线条，以及深蓝 `#2466B3` / 浅蓝 `#84B9DE`。登录页和侧栏自动同步，字体与布局沿用页面现状。组件、布局 README、前端 README 和 HANDOFF 同步当前标识说明。

纯展示变更，不新增 API、权限或数据库变更。项目没有既有 favicon，此次没有增加独立 favicon。

## 验证与部署

2026-12-04 22:13–22:15（Asia/Shanghai）实际完成：

- `prettier --check src/ui/components/BrandMark.vue` 与同文件 ESLint 通过。
- `npm test -- tests/unit/auth-login.test.ts tests/unit/navigation.test.ts`：2 文件、26/26 通过。
- `npm run build`：类型检查与 Vite 构建通过。原有 Three.js 动态模块仍有大于 500 kB 的警告，本次没有修改该模块。
- `bash tools/ops/docker-verify.sh up -d --no-deps --build web`：本地 web 镜像重建并替换成功，容器为 healthy；入口 `http://127.0.0.1:18080`。
- Chrome 实际访问部署入口，验证 Logo 的 SVG 路径、viewBox 与配色：1440 × 960 登录页为 54px，侧栏展开和收起均为 43px；390 × 844 登录页为 44px，页面无横向溢出。
- 使用合成管理员账号登录系统页、收起／展开导航并退出成功，浏览器未出现 pageerror。
- 人工查看登录页、侧栏和收起导航三张局部截图：图形完整，文字与图形没有重叠，双色 Z 可辨识。

本轮验证针对 Logo 与登录／导航基本行为，不代替登录页 Three.js 主视觉、GPU 生命周期或全部业务功能验收。

证据保存在 `outputs/logo-concepts-20261204/`：`A-应用验证.json`、`A-登录页实际效果.png`、`A-侧栏实际效果.png`、`A-收起导航实际效果.png`。概念图与透明 SVG 同目录保留。
