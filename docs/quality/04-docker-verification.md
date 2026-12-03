# Docker 隔离部署验证

## 管理员导航修复补充（2026-12-03）

管理员登录接口返回 200，但 `/system` 错误要求 `dashboard:read`，
无权限守卫又回退到管理员首页 `/system`，造成自我重定向。
将系统概览改为 `system:manage`，菜单补上同权限入口；守卫只有在首页可访问且
不同于目标页时才回退，否则中止导航。登录页面等待导航并展示失败信息。

`node --test tests/unit/router.test.mjs` 通过：实际路由与 store 的管理员首页、
从 dashboard 回退、主管/护理员首页、匿名跳转，以及缺少首页权限时三种目标的中止。
测试使用内存 history 和空页面组件，不代替浏览器视觉 E2E。
TypeScript 校验、前端镜像构建通过；web 容器重建后健康。
部署资源已确认包含修正后的系统概览权限，带 Origin 的三角色登录与已有业务数据检查通过。

## 登录代理修复补充（2026-12-03）

用户实际浏览器登录出现“服务响应格式异常”。携带
`Origin: http://127.0.0.1:18080` 复现后，后端返回 403 纯文本
`Invalid CORS request`，前端解析 JSON 失败。此前验收脚本未携带 Origin，遗漏了这一场景。

修复 `apps/admin-web/nginx.conf` 两处 API 代理：Host 与 X-Forwarded-Host
都使用 `$http_host` 保留外部端口，流式代理也补齐 X-Forwarded-Proto。
实测仅修改 Host 仍失败；补齐 X-Forwarded-Host 后通过（Java 启用了 framework 代理头解析）。
仅重建替换 web 容器，未修改 Java 权限、CSRF 或跨域白名单。

`tools/ops/verify-docker.py` 已增加 Origin。修复前该脚本稳定复现 403；
修复后 `check` 通过三角色登录、携带会话 Cookie 的 /me、权限、已有档案与任务、首页接口。
无 CSRF 请求仍返回 403，非授权来源 `http://untrusted.example` 仍返回 403。
Nginx 配置检查及前端构建通过。此次为含浏览器来源头的 HTTP 回归，未宣称浏览器交互 E2E 通过。

日期：2026-12-03（Asia/Shanghai）。在用户本机 Docker Desktop 实际执行。
本次只验证基础业务容器部署，不将 Claude 先前沙箱测试记作本次复测。

## 环境与隔离

- Docker Engine 29.8.2、Compose v5.6.0、Linux ARM64 容器；Docker 可用 10 CPU、约 7.75 GiB 内存。
- 项目名 `zhiyiyunhu-verify`；服务 MySQL、Redis、business-api、web。
- 专用网络 `zhiyiyunhu-verify_backend`，专用卷 `mysql-data`、`redis-data`、`app-files` 均带项目名前缀。
- 唯一宿主机入口 `127.0.0.1:18080`；MySQL、Redis、Java 没有发布宿主机端口。
- 内存上限 MySQL/Java 各 1 GiB、Redis/Nginx 各 256 MiB。重建验收后采样合计约 626 MiB，非性能基准。
- 随机 MySQL/Redis 密码仅保存在忽略提交的 `.local/docker-verify.env`（0600）。业务演示账号仍使用 README 中的演示密码，仅限本地验证。
- 用户已停止其他项目；本次未启动、删除或修改其容器/卷。开始剩余约 31 GiB，结束约 27 GiB，未执行缓存清理。

## 实际发现及修复

1. `eclipse-temurin:17-jre-alpine` 拉取返回 `no matching manifest for linux/arm64/v8`。Java 运行镜像换成 `eclipse-temurin:17-jre-jammy`，验证包含 wget，实际 Java 17.0.21.1。
2. Dockerfile 检查 `/actuator/health/liveness`，原配置没有显式启用 probes。Compose 增加 `MANAGEMENT_ENDPOINT_HEALTH_PROBES_ENABLED=true`，实际总健康返回 UP，包含 liveness/readiness。
3. 原 `dependency:go-offline` 经约 579 秒因 Maven Central TLS 握手中断失败。改为使用独立 Maven 缓存直接 `mvn -B -ntp package`，实际编译和测试后打包成功，不跳过测试。
4. 添加两个 `.dockerignore`，排除本地依赖、构建产物、环境文件，Java 额外排除本机复制的前端静态文件。
5. Compose 将 `ZYHH_SEED_ENABLED` 和 `ZYHH_SESSION_SECURE` 接入环境变量；验证默认仍为 true/false。

首次 BuildKit 读取部分镜像元数据时认证连接超时；先通过 Docker Engine 拉取原官方镜像后，构建成功。未更改全局镜像源、Docker 代理或证书验证。

## 验证结果

| 检查 | 结果 |
|---|---|
| 合并 Compose 配置校验 | PASS |
| Vue TypeScript 校验、生产构建、Nginx 镜像 | PASS |
| Java 从源码编译与镜像打包 | PASS；本次构建 122 个源文件 |
| Java 单元测试 | 7 项，0 失败/错误/跳过 |
| 空数据库自动迁移 | V1–V7 全部成功；共 30 张表（含 Flyway 历史表） |
| 四个服务健康状态 | 全部 healthy；Java 总健康 UP |
| 三角色登录与 /me | PASS |
| 匿名接口 /me、无 CSRF 登录 | 分别 401、403 |
| 合成档案创建、分配与角色数据权限 | PASS；未分配护理员 404，管理员读老人 403 |
| 楼栋/楼层/房间/床位、入住/转床/退住 | PASS |
| 计划发布、生成两条任务、再次生成 | PASS；首次 created=2，再次 created=0/existing=2 |
| 护理员开始及完成任务、首页统计/图表接口 | PASS |
| 删除容器与网络（保留卷）后重新创建 | PASS；重新登录后档案、已完成任务与结果保留 |
| HTTP 首页、登录路径、首页路径、JS/CSS | 200，SPA HTML 与资源可获取 |
| 浏览器视觉与交互 E2E | 未执行成功：当前聊天工具返回 Local browser access is unavailable |

验收命令与本地凭据创建步骤见 `deploy/compose/README.md`。
执行过：

```bash
bash tools/ops/docker-verify.sh config --quiet
bash tools/ops/docker-verify.sh build web
bash tools/ops/docker-verify.sh build business-api
bash tools/ops/docker-verify.sh up -d --wait --wait-timeout 180
python3 tools/ops/verify-docker.py seed
bash tools/ops/docker-verify.sh down
bash tools/ops/docker-verify.sh up -d --wait --wait-timeout 180
python3 tools/ops/verify-docker.py check
```

`seed` 通过 Java API 写入合成数据，`check` 读取 `.local/docker-verify-state.json` 检查重建后数据。
结束时保留四个健康容器与测试数据供用户演示。

## 边界与待办

- 当前源码已含 V6/V7 和额外源文件，与先前交付摘要中的“5 个迁移、93 个类”不同；本次以实际构建输入为准。未检查或启动 AI 服务，不对 AI 功能完成情况作结论。
- 未复跑先前 17 项浏览器 E2E、并发抢床、并发任务生成及 Redis 停机场景；本次防重为顺序重复请求。
- 持久化验证是保留卷重建，不是备份恢复；未验证 Redis 会话跨重建连续性或文件上传持久化。
- npm 构建提示 3 项 moderate 依赖告警及大于 500 kB 的 chunk；未执行破坏性依赖升级，本次不包含安全审计或前端性能优化。
- 运行镜像使用版本标签，尚未全部固定 digest；本机部署验证通过不代表生产验收完成。
