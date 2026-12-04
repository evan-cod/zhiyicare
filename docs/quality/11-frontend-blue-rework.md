# 11 · 前端蓝调改版与玻璃心脏

日期：2026-12-04
范围：`apps/admin-web`（未改 Java / Python / 数据库 / API 契约）

## 一、为什么改

用户指出 `10-frontend-light-rework.md` 那版的紫灰配色「很丑，和示例图片的完全不一样」，
真正的参考对象是两张图：

1. 蓝色 3D 医疗主视觉——淡蓝渐变天幕、半透明胶囊导航、巨大的浅色标题、**玻璃质感的心脏** +
   玻璃胶囊 + DNA + 玻璃听诊器，一道发光的青蓝心电图横穿其间，下方是磨砂玻璃卡；
2. 浅色仪表盘——灰蓝画布、白色圆角外壳、胶囊选中导航、玫瑰/薰衣草/薄蓝三张统计卡配白色圆形图标、
   柱状图带虚线峰值与浮标、粉色圆环进度、深藏青主按钮。

要求：把参考图的色彩重做并融进项目，同时项目自身的配色也要改。

## 二、改了什么

### 设计系统（`src/styles/global.css`）

| 项 | 10 号文档 | 现在 |
| --- | --- | --- |
| 画布 | 浅紫灰 `--paper #ecebf0` | 冷调蓝灰 `--paper #f3f4f9`（`--paper-2/#eaecf4`、`--paper-3/#dfe3ee`） |
| 主色 | 玉青 `--jade`，紫 `--iris` | 唯一蓝 `--brand #3952d8`，亮 `#6a7ff0`，深 `--brand-deep #1e2a6b`，浅 `--brand-soft #e6eafd` |
| 统计卡 | 语义色面板 | 参考稿的 `--tile-rose/lilac/sky` 三色底 + 白色圆形图标 |
| 主视觉 | 粉紫洗白卡 | 蓝色舞台 `--stage-top/mid/low` |
| Element Plus | primary 深墨 | primary 深藏青、light 1–9 全蓝、焦点环/选中/分页/标签同步 |

`--zyyh-*` 旧变量名保留，映射到新 token，页面不必整体重命名。
全站 `var(--iris)` → `var(--brand)`，绿色/紫色发光底（`rgba(47,125,100,…)`、`rgba(79,185,143,…)`）
换成蓝色，只在警示语义处保留 `--amber/--coral`。

### 玻璃心脏（`src/shared/three/heartScene.ts`）

- 本体：低不透明 `MeshPhysicalMaterial`（`opacity ≈ 0.34`、clearcoat、薄虹彩），色 `#6ea8f0`，
  环境贴图改为冷调棚拍（顶部纯白 → 浅蓝灰 → 深蓝灰），关键光/轮廓光/补光都降强度，
  靠边缘而不是大面积高光表现体积。
- 轮廓：自写菲涅尔着色器（加法混合）在掠射角堆亮。**必须 `FrontSide`**——初版用 `DoubleSide`，
  背面法线背对相机，`dot` 为负被夹到 0，`f` 恒为 1，整颗心被涂成实白（截图可见）。
  调试方法：把本体与菲涅尔分别 `visible = false` 对比。
- 心电图：`EcgCurve`（分段线性，保留 R 波尖峰）+ 两层 `TubeGeometry`（宽光晕 + 细亮芯），
  青蓝 `#1f8fe0`，因为舞台是浅蓝，**不能用加法混合**，否则在白底上消失；
  一个 sprite 光点沿曲线匀速行进，亮度随双拍心跳起伏。
- 光晕缩到 5.2 并压到 0.12，`stage-heart` 去掉 `overflow: hidden`，避免光晕 sprite 被裁出矩形亮边。
- 修掉 three r187 的废弃属性：`iridescenceThicknessRange` → `iridescenceThicknessMinimum/Maximum`
  （原先控制台每次加载都告警）。
- 释放列表加入 `fresnelMat`、`coreMat`，其余沿用 `dispose()`。

### 页面

- 首页 `DashboardPage.vue`：整块 `.stage` 变成带圆角的蓝色渐变舞台 + 两团漂移柔光球；
  标题两行（问候 / 姓名），姓名用白→浅蓝渐变文字；CTA 主按钮 `--brand-deep`、次按钮磨砂玻璃；
  指标卡换成三色底 + 白圆图标，完成率圆环中心显示百分比；床位条改蓝色系。
- `TrendChart.vue`：总数画成浅蓝轨道柱（带描边），完成数蓝色渐变覆盖，最后一根加亮；
  顶部虚线标出峰值（`MarkLineComponent`），`grid.top` 上调给标签留位。
- `MainLayout.vue`：品牌方块改蓝渐变；导航选中态从「白底 + 左侧竖线」改为参考稿的**蓝色胶囊**；
  头像块、状态点、顶栏吸顶底色同步。
- `LoginPage.vue`：底色光团、品牌方块、标题渐变、输入焦点环全部转蓝。
- 其余页面（知识库、床位、档案、护理计划/任务、报告、AI 助手、系统）只做 token 级换色，
  结构、权限判断、请求流程未动。

## 三、验证（实际执行）

| 项目 | 命令 | 结果 |
| --- | --- | --- |
| 格式 | `npm run format:check` | 通过 |
| 静态检查 | `npm run lint` | 0 error，1 warning（`v-html`，内容经 DOMPurify） |
| 类型 | `npx vue-tsc --noEmit` | 通过 |
| 单元测试 | `npm test` | 5 文件 / 21 用例通过 |
| 路由测试 | `npm run test:router` | 通过 |
| 生产构建 | `npx vite build` | 通过；vendor 分块 three 565 kB / echarts 513 kB / element 529 kB，均在既有预期内 |
| 运行验证 | Vite dev + `ZYAI_DEV_API_TARGET=http://127.0.0.1:18080`（已启动的 compose 栈） | 1440×900 与 375×812 截图核对：首页舞台、玻璃心脏、心电图、三色指标卡、趋势图虚线峰值、知识库、护理任务、报告、床位、AI 助手、登录页；控制台无报错、无 three 废弃告警 |

实测问题：

1. 菲涅尔双面导致心脏被涂成实白（见上）。
2. 心电图加法混合在浅蓝舞台上不可见，改普通混合并加深到 `#1f8fe0`。
3. `Format.TrendChart.vue` 因 `<script setup>` 开头缺失导致 Prettier 解析失败，补回后通过。
4. 375px 下光晕 sprite 被容器裁出矩形亮边，改为不裁切 + 缩小光晕。

## 四、未覆盖

- 心脏场景仍无自动化测试（依赖 WebGL），只做人工截图验证。
- 报告分析轮询、床位布局在窄屏的逐页截图回归未做。
- 参考图中的玻璃胶囊、DNA 螺旋、玻璃听诊器未实现，只实现了心脏 + 心电图。
