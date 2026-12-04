# AI Docker 启动验证（2026-12-03）

环境：本机 Docker Desktop，独立项目 `zhiyiyunhu-verify`，入口 `http://127.0.0.1:18080`。
配置来自 `.local/docker-verify.env`，本文不记录凭据。

## 实际完成

- 拉取 `mongo:7.0` 与 `python:3.11-slim`，构建 AI 镜像并启用 `ai` profile。
- AI、MongoDB、Java、MySQL、Redis、web 六个容器最终均 healthy。
- AI `/health` 的 status、mongo、chroma 均为 UP；MongoDB ping 成功。
- AI 内部接口未携带令牌返回 403；AI 调用 Java 已发布知识版本接口返回 200。
- 在 AI 容器内真实调用配置的 `qwen4-max` 与 `text-embedding-v4` 成功，向量为 1024 维。
- 经网页同源入口登录主管账号、新建合成会话、读取空消息成功。
- 合成问题“你好，今天天气如何？”走意图识别与范围拒答，SSE 收到 accepted、stage、delta、done，无 error。
- 经 Java 接口读回已保存的助手回答；测试会话通过业务接口归档。
- 重建 web 后再次验证新建会话与读取消息成功。
- `python3 tools/ops/verify-docker.py check` 通过：三角色登录、数据权限、已保存档案、已完成任务、首页接口。

## 启动中修复

1. Docker Hub 基础镜像认证连接超时，单独重试拉取后成功。
2. 安装 curl 的 Debian 软件源返回 502。AI Dockerfile 改用 Python 标准库执行健康检查，取消 curl 安装，并检查 MongoDB、Chroma 的健康字段。
3. Nginx 的 `/api/v1/ai/conversations/` 前缀导致集合 POST 自动 301，Location 丢失外部端口。改为无尾斜杠前缀，并重建 web；新建会话不再跳转。

## 验证边界

- 本次没有复跑知识文档导入、带来源的护理问答、报告提交与审核全链路，也没有进行浏览器视觉验收。
- Chroma 启动日志有 telemetry `capture()` 参数兼容性报错；健康检查通过，本次未验证向量写入与检索，不据此声称完整知识链路通过。
- 流式验证初次脚本误断言消息数至少为 2；当前实现保存助手回答、将用户问题保存在请求记录中。后续改为核对助手回答非空并成功读回，未修改消息存储实现。

## 启动命令

在仓库根目录运行：

```bash
bash tools/ops/docker-verify.sh --profile ai up -d --build --wait --wait-timeout 180 ai-service mongodb
```

前端配置改动后重建：

```bash
bash tools/ops/docker-verify.sh --profile ai up -d --build --no-deps --wait --wait-timeout 120 web
```
