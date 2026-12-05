# 智颐云护 · 智能养老机构管理平台

服务机构：和孝养老服务有限公司。单机构、单仓库。
项目已经部署并发布：https://zhiyi-care-preview.app.workbuddy.host/login?redirect=/dashboard?sharecode=MMNIONDMOM

**四个部分都已实现可运行**：Java 业务服务（Spring Boot + MyBatis-Plus + Flyway）、
Python AI 服务（FastAPI + LangGraph + Chroma + MongoDB）、Vue 管理端、Docker Compose 部署。

> **接手继续开发请先读 [`docs/HANDOFF.md`](docs/HANDOFF.md)**：包含架构决策、模块完成度、
> 已验证范围、踩过的坑和下一阶段任务清单。

## 已实现并验证（业务基线 2026-12-03，前端更新 2026-12-04）

| 能力 | 实现位置 | 验证方式 |
|---|---|---|
| 三角色登录、服务端会话、CSRF | `identity` + `platform/security` | 三账号登录、无 CSRF 拒绝 403、登出后 401 |
| 数据范围隔离 | `resident/application/ResidentAccessService` | 护理员看不到未分配老人；越权返回 404 不泄露存在性 |
| 老人档案 CRUD 与乐观锁 | `resident` | 版本冲突返回 409 VERSION_CONFLICT |
| 楼栋—楼层—房间—床位、入住/转床/退住 | `facility` + `admission` | 并发抢同一床只成功一次；退住释放占用 |
| 护理计划草稿/发布/归档 | `careplan` | 重复发布拒绝；时间段格式校验 |
| 批量任务生成 + 按老人 Redis 锁 + dedup 唯一 | `caretask` | 5 个并发请求只产生 20 条、无重复 dedup_key |
| 任务状态流转与执行记录 | `caretask` | 执行/完成/取消/重开/改派/更正，全部追加记录 |
| 首页统计缓存 | `dashboard` + `platform/redis/ScopedCache` | 按角色分键；提交后失效；Redis 故障返回 503 而非裸 500 |
| Vue 管理端 | `apps/admin-web` | 2026-12-04 雾蓝全站重建后完成可读性与密度调整；202 项单元测试、路由测试、构建通过；本轮桌面/窄屏范围见 [质量记录](docs/quality/15-frontend-readability-density.md)，三角色重建验收见 [前轮记录](docs/quality/14-frontend-mist-blue-rebuild.md) |
| 私有文件与授权下载 | `file` | 扩展名白名单、SHA-256、路径穿越防护、按报告归属老人授权 |
| 报告输入版本与提交 | `aireport` | 提交后锁定，补充资料建新 revision |
| 回调幂等与乱序防护 | `ReportCallbackService` | 52 项断言通过（见 `docs/quality/04-report-flow.md`） |
| 审核三态 | `ReportController#review` | 确认/驳回/要求补充，绑定 revision+attempt+resultVersion |
| 知识库文档维护 | `knowledge` + Python `knowledge_ingest` | 批量上传 Markdown/TXT、网页编辑、索引后自动发布、缺失索引恢复与删除验证 |
| LangGraph 问答图 | `graphs/chat` | 知识问答有引用、业务查询调白名单工具 |
| SSE 流式返回 | `AiStreamProxy` + `shared/stream/sse.ts` | accepted/stage/delta/citation/done 全事件 |
| 报告 AI 分析 | `AiServiceReportSubmission` + Python | 真实分析 → 回调 → 待审核 → 确认 |

## 本地运行

```bash
# 依赖：JDK 17、Node 20+、MySQL 8.0、Redis 7
# 1. 建库（表结构由 Flyway 自动迁移）
mysql -uroot -e "CREATE DATABASE zhiyiyunhu CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci"

# 2. 构建前端并放入后端静态目录（同源访问）
cd apps/admin-web && npm install && npm run build
rm -rf ../services/business-api/src/main/resources/static
mkdir -p ../services/business-api/src/main/resources/static
cp -r dist/. ../services/business-api/src/main/resources/static/

# 3. 构建并启动后端
cd ../services/business-api && mvn -DskipTests package
java -jar target/zhiyiyunhu-business-api.jar

# 打开 http://127.0.0.1:8080
```

演示账号（首次启动自动创建，密码见 `SQL` 种子或下表）：
`supervisor / Super@123456`（护理主管）、`caregiver / Care@123456`（护理员）、`admin / Admin@123456`（管理员）。

Docker Compose 方式见 `deploy/compose/README.md`。

2026-12-03 本机 Docker ARM64 隔离部署已验证：四服务健康、基础业务接口闭环、
保留数据卷重建后档案与任务仍在。验证环境入口 `http://127.0.0.1:18080`，
范围与未覆盖项见 `docs/quality/04-docker-verification.md`；本次未复跑浏览器 E2E。

## 配置项

| 环境变量 | 默认 | 说明 |
|---|---|---|
| `DB_HOST` / `DB_PORT` / `DB_NAME` / `DB_USER` / `DB_PASSWORD` | 127.0.0.1 / 3306 / zhiyiyunhu / root / 空 | MySQL 连接 |
| `REDIS_HOST` / `REDIS_PORT` / `REDIS_PASSWORD` | 127.0.0.1 / 6379 / 空 | 会话与缓存 |
| `ZYHH_SEED_ENABLED` | true | 首次启动创建角色与演示账号；生产应关闭 |
| `ZYHH_SESSION_SECURE` | false | HTTPS 部署必须设为 true |

## 目录

`apps/admin-web` 前端、`services/business-api` Java 服务、`services/ai-service` AI 服务、
`contracts` 接口契约、`database` 数据设计、`deploy` 部署、`docs` 设计与验收文档、`tests` 跨服务测试。

## AI 服务

`services/ai-service`：FastAPI + LangGraph + Chroma + MongoDB，调用 OpenAI 兼容端点
（当前为阿里云百炼 qwen4-max / text-embedding-v4）。

```bash
cd services/ai-service
pip install -e .          # 或按 pyproject.toml 安装
export ZYAI_LLM_API_KEY=...
export ZYAI_EMBEDDING_API_KEY=...
PYTHONPATH=src python3 -m uvicorn zhiyi_ai.main:app --port 8001
```

Java 侧通过 `ZYHH_AI_BASE_URL` 指向该服务。

## 还未实现

真实 OCR（PDF/图片只登记不解析，明确返回 NEEDS_INPUT 而非编造）、
SSE 断线后的结果恢复查询接口、知识文档的 PDF/Word 解析、多轮历史摘要压缩。

### 护理助手回答方式（2026-12-03 更新）

先检索已发布文档，结合模型通用知识回答；无相关文档时提供通用护理知识。
引用文档的内容标注编号，页面可查看标题、版本、章节与原文片段，通用知识明确区分。
机构业务数据仍必须走 Java 授权查询，不由模型补造。来源标记和检索降级提示随历史保存。

### 护理知识库维护（2026-12-04）

管理员或护理主管登录后进入「知识库」。用「上传文档」多选 UTF-8 的 Markdown/TXT，也可粘贴正文。
打开文档后用「编辑正文」保存新版本。索引成功后自动发布，失败可在「版本管理」中查看并重试。
AI 服务启动后补齐缺失索引、继续未完成的任务，并清理已删除或退役版本的向量。
在「版本管理」中可以删除单份文档及其所有版本。

### 代码与遗留数据清理（2026-12-04）

移除已退出调用链的前端辅助逻辑、Java 死代码、未使用依赖和 Python 空包占位；现用页面、CSS、动画和 3D 源码未改。演示数据入口增加已有档案保护，避免重复追加明细。清理范围、实际测试结果及保留的数据见 [清理验收记录](docs/quality/21-unused-code-cleanup.md)。
