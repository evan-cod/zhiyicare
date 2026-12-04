# 护理助手连接失败修复（2026-12-03）

## 现象与证据

用户 Chrome 访问 `http://127.0.0.1:18080/ai`，进入页面提示网络连接失败，无法加载会话或发送。
六个 Docker 容器均 healthy，直接请求会话集合接口能正常返回鉴权响应。
在用户当前 Chrome 控制台确认，失败请求实际指向
`http://127.0.0.1/api/v1/ai/conversations/`，报 `net::ERR_CONNECTION_REFUSED`，外部端口已丢失。
这与此前 Nginx 自动 301 的目标一致：服务端配置虽已修复，浏览器仍复用旧跳转缓存。

## 修改

- `shared/api/http.ts`：JSON、CSRF 初始化、上传请求均使用 `cache: 'no-store'`，跳过历史 HTTP 缓存。
- `shared/stream/sse.ts`：流式请求同样禁止使用 HTTP 缓存。
- `nginx.conf`：HTML 入口返回 `Cache-Control: no-cache`，刷新时校验入口版本。
- API 路径、请求和响应结构、权限、数据库均未变更；保留当前工作区已有改动。

## 实际验收

- 本机 `npm run build --prefix apps/admin-web` 通过（vue-tsc + Vite）。
- `node --test apps/admin-web/tests/unit/router.test.mjs` 通过。
- Nginx 配置检查通过；`/ai` 返回 200 且包含 `Cache-Control: no-cache`。
- 为尽快恢复页面，先将本机构建产物与配置同步到当前 web 容器并 reload；随后完整执行
  `bash tools/ops/docker-verify.sh --profile ai up -d --build --no-deps --wait --wait-timeout 120 web`，
  镜像重建成功、替换容器 healthy，修复不依赖临时容器文件。
- 在原 Chrome、原护理员登录会话中普通刷新，成功加载会话，无需清空浏览器缓存。
- 点击新建成功，使用页面建议问题“今天还有多少护理任务没完成？”发送成功。
- 页面从“生成中”恢复“就绪”，显示完整回答；AI 日志确认模型请求和 Java 工具请求返回 200。
- 再次刷新原 Chrome 页面，已保存的助手回答成功读回，没有网络错误提示。

验证仅证明这次连接、发送、回答展示及读回链路恢复；没有重新评估回答统计口径或其他 AI 场景。
构建存在包体积警告，未阻断构建。
