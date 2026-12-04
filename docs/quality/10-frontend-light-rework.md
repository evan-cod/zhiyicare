# 10 · 前端浅色改版与 3D 心脏验证

日期：2026-12-03
范围：`apps/admin-web`（未改 Java / Python / 数据库 / API 契约）

## 一、为什么改

首轮深墨色改版被判定为「更丑」，用户给出 Dribbble「Patient Health Monitoring Dashboard」
截图作为方向，并要求两点：

1. 右上角心脏更清晰、更有 3D 感；
2. 整站按参考稿的浅色方向重做。

## 二、改了什么

### 设计系统

| 项 | 改前 | 改后 |
| --- | --- | --- |
| 画布 | 深墨 `#0d1014` 系 | 浅紫灰 `--paper #ecebf0` |
| 内容面板 | 深色玻璃 `.panel` | 白卡 `.panel`（1px 描边 + 分层阴影），深墨变体保留为 `.panel-ink` |
| 状态色 | `*-bright` 用于前景 | 白色底用基色 `--jade/--amber/--coral/--iris`，`*-bright` 仅用于深底与发光 |
| 导航 | 深色竖向列表 | 白卡侧栏 + 胶囊选中态 + 玉青渐变指示条 |
| 标题 | 600 字重 | 800 字重、`letter-spacing -0.045em`、首页 `clamp(38px,5vw,72px)`、登录页最高 104px |

### 3D 心脏（`src/shared/three/heartScene.ts`）

- 几何：`THREE.Shape` 贝塞尔心形 → `ExtrudeGeometry`（depth 26、bevel 14/11、curveSegments 72），`center()` + 缩放 + 翻转。倒角产生真实厚度与边缘高光。
- 材质：`MeshPhysicalMaterial`，`clearcoat 1`、`sheen 1`、`roughness 0.34`、`metalness 0.02`。
- 反射：运行时用 canvas 画 512×256 等距柱状渐变（主高光 + 玉青边缘光），`EquirectangularReflectionMapping` 后经 `PMREMGenerator` 生成环境贴图。**不引入 `three/examples` 的 `RoomEnvironment`**，避免额外体积。
- 动效：1.15s 周期双拍心跳（`beat(phase,0.16)*0.85 + beat(phase-0.22,0.14)*0.45`）驱动缩放 5.5%；正弦自转 + 指针视差；光晕与地面投影随心跳缩放/变淡；可选双圆环慢转。
- 健壮性：`ResizeObserver` 重设相机与像素比；页面隐藏暂停；`prefers-reduced-motion` 只渲染一帧；WebGL 创建失败降级为 CSS 径向渐变；`dispose()` 释放几何、材质、两张 sprite 贴图、环境贴图与 renderer。
- 计时：改用 `performance.now`，不用在 r187 已废弃的 `THREE.Clock`（浏览器控制台原本会持续告警）。

### 体积与加载

- Element Plus 从整包注册改为 `src/app/element.ts` 按需注册（26 个组件 + `v-loading` + 中文包 + 逐组件样式）。
  - Element JS：952 kB → 529 kB（gzip 308 → 173 kB）
  - Element CSS：整包约 350 kB → 219 kB（gzip 28 kB）
  - 已核对 `el-date-editor / el-loading / el-upload / el-timeline / el-scrollbar` 等间接样式均在产物中。
- `vite.config.ts` 增加 `manualChunks`：`vendor-vue` 115 kB、`vendor-element` 529 kB、`vendor-echarts` 495 kB、`vendor-three` 564 kB，业务页面按路由懒加载。

## 三、清理

- 删除 `src/shared/components/PulseArt.vue`（已无引用）。
- 删除 `src/assets/medical-hero.png`、`medical-hero-color.png`、`medical-reference.png`——均来自用户提供截图裁片，不满足发布素材授权要求。
- `nginx.conf` SSE 分支补齐 `X-Real-IP` / `X-Forwarded-For`（更长的前缀会覆盖 `location /api/`，原配置会丢掉真实 IP）；已 `nginx -t` 通过。

## 四、验证（实际执行）

| 项目 | 命令 | 结果 |
| --- | --- | --- |
| 格式 | `npm run format:check` | 通过 |
| 静态检查 | `npm run lint` | 0 error，1 warning（`v-html`，已加注释说明内容经 DOMPurify） |
| 类型 | `npm run typecheck` | 通过 |
| 单元测试 | `npm test` | 5 文件 / 21 用例通过 |
| 路由测试 | `npm run test:router` | 通过 |
| 生产构建 | `npx vite build` | 通过，无 >1 MB chunk |
| 运行验证 | Vite dev + `ZYAI_DEV_API_TARGET` 指向已启动 compose 栈 | 三角色登录；首页概览、体检报告列表/详情、知识库列表 + 阅读抽屉、床位、护理计划、护理助手均实际渲染；控制台无报错（仅 Vite HMR WebSocket 与一次业务 500，均与环境有关） |

修复的实测问题：

1. `TodayTasks` 把 `tone-*` 同时加在整行和状态标签上，导致任务行被整块染绿 → 只保留在状态标签。
2. Prettier 把多语句内联事件处理器拆成非法表达式，构建报 `Unexpected token` → 改为具名函数 `resetAndLoad()` / `previewVersion()`。
3. `vue/multiline-html-element-content-newline` 与 Prettier 互相翻转 → 在 ESLint 规则里关闭该项，换行交给 Prettier。
4. 375px 下首页标题把「护理主管·示范」拆成两行且末字孤行 → 窄屏让姓名整体换行，`text-wrap: balance`。
5. 知识库表格在窄屏固定操作列压住内容；CSS 隐藏列不会让 Element Plus 重算列宽 → 改为 `v-if` 响应式列 + 窄屏列宽，实测滚动宽度等于容器宽度。

## 五、未覆盖

- 心脏场景没有自动化测试（依赖 WebGL），只做了人工与截图验证。
- 报告分析轮询、床位布局在 375px 窄屏的逐页截图回归未做。
- Java / Python / 契约 / 镜像的 CI 仍未建立，本次只新增前端 `web.yml`。
