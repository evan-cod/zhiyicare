# 交接文档：智颐云护项目现状与后续工作

> 面向接手继续开发的人（或 Claude Code 会话）。读这一份就能开工，不需要翻聊天记录。
>
> 生成日期：2026-12-03。所有"已实现"都指可运行且经实测，不是设计稿。

---

## 1. 项目是什么

「智颐云护」是**和孝养老服务有限公司**的养老机构管理平台，学生简历项目（校企合作）。单机构，不面向多租户 SaaS。

三个角色，边界是硬约束：

| 角色 | 能做什么 | 明确不能做什么 |
|---|---|---|
| 管理员 ADMIN | 账号、系统配置、床位结构、知识库发布 | **不能看任何老人业务数据**（档案、报告、床位入住、AI 查询都没有权限） |
| 护理主管 SUPERVISOR | 全机构老人业务：档案、入住、护理计划、任务、报告审核 | 不执行护理任务 |
| 护理员 CAREGIVER | 只看分配给自己的老人、执行本人任务 | 不能建计划、不能审核报告 |

权限在后端每个接口校验，前端隐藏菜单只是体验优化。

---

## 2. 怎么跑起来

### 依赖

JDK 17、Maven 3.9、Node 20+、Python 3.10+、MySQL 8.0、Redis 7.2、MongoDB 7.0。

### 本地启动（沙箱验证过的顺序）

```bash
# 1. 数据库
mysql -uroot -e "CREATE DATABASE zhiyiyunhu CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci"
# 表结构由 Flyway 在 Java 启动时自动迁移（V1–V9）

# 2. Redis / MongoDB
redis-server --port 6379
mongod --dbpath <数据目录> --port 27017

# 3. Python AI 服务（要先起，否则报告提交会失败）
cd services/ai-service
pip install -e .
export ZYAI_LLM_API_KEY=sk-your-dashscope-key
export ZYAI_EMBEDDING_API_KEY=$ZYAI_LLM_API_KEY
PYTHONPATH=src python3 -m uvicorn zhiyi_ai.main:app --port 8001

# 4. 前端构建并嵌入后端（同源访问，避免跨域）
cd apps/admin-web && npm install && npm run build
rm -rf ../services/business-api/src/main/resources/static
mkdir -p ../services/business-api/src/main/resources/static
cp -r dist/. ../services/business-api/src/main/resources/static/

# 5. Java
cd services/business-api && mvn -DskipTests package
java -jar target/zhiyiyunhu-business-api.jar
```

打开 `http://127.0.0.1:8080`。

演示账号（首次启动 `IdentitySeeder` 自动创建）：

| 账号 | 密码 | 角色 |
|---|---|---|
| `supervisor` | `Super@123456` | 护理主管 |
| `caregiver` | `Care@123456` | 护理员 |
| `admin` | `Admin@123456` | 管理员 |

**生产必须关闭种子账号**：`ZYHH_SEED_ENABLED=false`。

### Docker

`deploy/compose/docker-compose.yml` 含六个服务：mysql、redis、mongodb、ai-service、business-api、web。

```bash
cd deploy/compose
cp ../env/.env.example .env   # 填 MySQL/Redis 口令、ZYAI_LLM_API_KEY
docker compose up -d --build
```

**注意**：这份 Compose 已在用户本机 Docker Desktop 实测（Docker Engine 29.8.2、
Compose v5.6.0、linux/arm64），业务四容器（mysql/redis/business-api/web）全部 healthy，
三角色登录、数据权限、档案与任务读写通过，详见 `docs/quality/04-docker-verification.md`。
AI 服务（ai-service + mongodb）未在 Docker 中实测，Compose 层面只做了配置校验。

隔离验证栈用 `tools/ops/docker-verify.sh`，固定入口 `127.0.0.1:18080`。
默认只跑业务四服务；AI 服务在 `ai` profile 下，需要真实密钥：

```bash
ZYAI_LLM_API_KEY=sk-... bash tools/ops/docker-verify.sh --profile ai up -d
```

---

## 2026-12-03 问答行为更新

护理知识问答现在优先使用已发布文档，并允许模型通用知识补充；无相关文档也生成通用护理回答。
正文 `[n]` 对应可展开的文档标题、版本、章节与完整检索片段，通用知识补充明确区分。
检索故障与无匹配分开提示；业务事实仍仅使用 Java 授权查询，失败时不能猜测。
SSE 与历史消息新增可选来源、检索状态和 warnings，Mongo 保存、Java 透传；无需 MySQL 迁移。
旧消息未记录来源时保留“历史回答”标记，不能推断为通用知识。具体契约见 `contracts/events/README.md`。

2026-12-04，问候、致谢、助手用途及模型信息由护理助手直接回应。Java 授权返回当前部署的对话模型供页面展示。
LangGraph 在生成正文时逐段发出 SSE，结束时校验引用并保存完整问答。页面显示生成进度、可停止接收，并在答案下方展示可展开的来源。
本地 Docker 六服务健康。Chrome 在 1440 × 960 和 375 × 812 验证了问候与布局，真实模型回答在结束前可见多次增长，刷新后仍能查看问答和引用。还验证了停止后立即提问、未登录及管理员助手资料访问限制。停止时的部分回答仅保留在当前页面。

## 3. 架构与关键设计决策

### 3.1 服务边界

```
浏览器 → Nginx/静态 → Java(业务+鉴权+代理) → Python(AI) → Chroma / MongoDB
                          ↓
                       MySQL / Redis / 私有文件卷
```

**铁律**：

- Java 是 MySQL 的唯一写入方，Python 不直连 MySQL。
- 浏览器只访问同源 `/api/v1`，不直连 Python、Mongo、Chroma。
- 跨模块只调对方 `api` 包的接口，不访问对方 Mapper。
- 内部接口 `/internal/v1/**` 不做 CSRF（无浏览器会话），靠 `X-Service-Token` 校验。

### 3.2 SSE 走 Java 代理（已定，简历要这么说）

浏览器 → Java 校验会话与数据范围 → 转发 Python 的 SSE → 逐帧回传浏览器。

Nginx 只做「禁用缓冲」：

```nginx
location /api/v1/ai/conversations/ {
    proxy_buffering off;
    proxy_read_timeout 300s;
}
```

**简历第 5 条应写**「由 Java 网关统一鉴权后代理 AI 流式响应」，不是「Nginx 分流 AI 请求」。

### 3.3 报告状态机（本项目最复杂的一块）

两条**独立**的状态轴，绝不能混用一个字段：

```
execution_status: DRAFT → SUBMITTING → QUEUED → RUNNING
                  → SUCCEEDED | FAILED | NEEDS_INPUT | CANCELLED

review_status:    NOT_READY → PENDING → CONFIRMED | REJECTED
                                ↘ NEEDS_MORE_INPUT → (新版本) → NOT_READY → PENDING
```

关键不变量：

1. 输入版本不可变。提交后只能通过 `POST /reports/{id}/revisions` 创建新 revision。
2. 审核绑定 `(inputRevision, attempt, resultVersion)`，任一不符返回 409 `VERSION_CONFLICT`。
3. `NEEDS_INPUT`（AI 读不出内容）≠ `NEEDS_MORE_INPUT`（主管要求补充资料）。
4. 回调按 `eventId` 去重；旧 attempt / 旧 revision / 低 resultVersion 一律 `IGNORED_STALE`。
5. 已 CONFIRMED 的结果，同版本回调不得重置为 PENDING。
6. 审核结论**不修改护理计划**，由主管在护理计划模块另行操作。

### 3.4 并发与幂等

- 护理任务批量生成：按 `residentId` 排序 → Redis 锁（带 owner token，Lua 脚本释放）→ 事务内插入 → `dedup_key` 唯一约束兜底。锁过期也不会产生重复任务。
- 报告提交：outbox 表 `integration_submission` 与业务写入同事务，调度器条件领取后投递，幂等键 `report:{id}:r{revision}:a{attempt}`。
- 会话：Mongo `chat_requests` 的 `(conversationId, clientRequestId)` 唯一索引 + `activeRequestId` 原子领取。

---

## 4. 代码地图与完成度

### Java：`services/business-api`（147 文件 / 约 8000 行）

| 模块 | 文件 | 状态 | 说明 |
|---|---|---|---|
| `identity` | 14 | ✅ | 登录、会话、角色权限、种子账号 |
| `resident` | 10 | ✅ | 档案 CRUD、护理员分配、数据范围 |
| `facility` | 13 | ✅ | 楼栋/楼层/房间/床位、`/bed-structure` 纯结构接口 |
| `admission` | 10 | ✅ | 入住、转床、退住、`BedOccupancyQueryService`（打破循环依赖） |
| `careplan` | 9 | ✅ | 项目字典、计划草稿/发布/归档 |
| `caretask` | 8 | ✅ | 批量生成、状态流转、执行记录 |
| `dashboard` | 4 | ✅ | 统计聚合 + Redis 缓存（按角色分键、TTL 抖动） |
| `file` | 10 | ✅ | 私有卷存储、SHA-256、授权下载、内部取源文件 |
| `aireport` | 24 | ✅ | 报告全流程、回调收件箱、outbox 调度 |
| `aichat` | 5 | ✅ | 会话管理、SSE 转发入口 |
| `knowledge` | 9 | ✅ | 文档/版本/导入触发/发布 |
| `assessment` | 0 | ❌ 空 | 入住评估，只有 README |
| `audit` | 0 | ❌ 空 | 审计查询，只有 README |
| `integration` | 0 | ❌ 空 | 只有 README，逻辑实际在 aireport |

### Python：`services/ai-service`（约 1900 行）

| 目录 | 状态 | 内容 |
|---|---|---|
| `api/routes` | ✅ | health / chat / knowledge / reports |
| `application` | ✅ | `dependencies`（容器）、`chat_service`、`knowledge_ingest` |
| `graphs/chat` | ✅ | `graph.py` `nodes.py` `state.py` `policies.py` |
| `graphs/report` | ✅ | `analyze.py` |
| `infrastructure` | ✅ | `mongo/client.py` `chroma/store.py` `llm/chat_client.py` `llm/embedding_client.py` `http/java_client.py` |
| `parsers` | ✅ | `chunker.py` `plain.py` |
| `callbacks` | ✅ | `java_callbacks.py`（含重试） |
| `tools` | ✅ | `business_tools.py`（白名单） |
| `core` | ✅ | `settings.py` |
| `jobs` `ports` `schemas` `prompts` `retrieval` `observability` | ❌ 空 | 仅规划 README；未使用的空 `__init__.py` 已清理 |

### 前端：`apps/admin-web`

2026-12-04 按用户新提供的五张参考图再次**全站展示层清零重建**。历史展示文件未用作设计依据；删除并重建 `src/ui/**`，保留 feature API、类型、组合函数、认证和网络处理。`index.html` 仍是唯一 HTML 入口。

- 视觉：雾蓝 `#BFDDF0`、玻璃蓝 `#88A8D9`、奶白 `#FBFAF4` 与墨黑；浅色主导航、紧凑业务卡片、原生表格与圆角表单。按最新可读性反馈将正文与辅助文字统一为标准黑色 `#000000`，标题、表头与关键数值加粗；操作蓝为 `#2168B0`，钴蓝 `#3080D8` 保留作装饰。原始七位雾蓝色值按用户意图归一。
- AI：独立蓝白淡紫渐变、居中问候、磨砂输入框和黑色发送按钮；沿用主导航，会话历史放进抽屉。
- 共享 UI：原生 dialog 弹窗/抽屉、状态标签、toast、内联 SVG 图标；忙碌关闭保护、键盘焦点归还、窄屏隐藏导航 inert。
- 图表：HTML/CSS 七日任务柱状图、SVG 床位环图。移除未使用 ECharts 依赖与分包配置，不引入旧 UI 库。
- 业务：沿用权限、CSRF、请求竞态防护、SSE、报告版本绑定。任务记录更正前端适配器补接已有契约，不改后端或数据库。
- 验收：全站重建范围见 `docs/quality/14-frontend-mist-blue-rebuild.md`，随后可读性、信息密度和图表调整见 `docs/quality/15-frontend-readability-density.md`，标准黑色文字与粗体验收见 `docs/quality/16-frontend-black-text.md`；`06–13` 是历史记录。页面和组件职责见 `src/ui/**/README.md`。

| feature | 状态 | 页面 |
|---|---|---|
| `auth` | ✅ | 登录 |
| `dashboard` | ✅ | 首页统计 + HTML/CSS/SVG 图表 |
| `residents` | ✅ | 列表 + 详情 + 编辑弹窗 |
| `beds` | ✅ | 床位布局 / 结构模式（管理员） |
| `care-plans` | ✅ | 计划列表 + 新建 + 生成任务 |
| `care-tasks` | ✅ | 我的任务 / 全机构任务 |
| `reports` | ✅ | 列表 + 详情 + 审核 |
| `ai-workbench` | ✅ | 流式问答 + 引用（marked + DOMPurify） |
| `knowledge` | ✅ | 批量上传、在线编辑、索引进度、版本发布与删除 |
| `system` | ✅ | 管理员概览 |
| `admissions` `assessments` `audit` | ❌ 空 | 无页面（入住操作在床位页完成） |

### 数据库：9 个迁移（V1–V9）

identity / resident / facility+admission / care / idempotency+audit / file_object / ai_report / knowledge+chat / knowledge_auto_publish。

**规则**：已应用的迁移不可改写，只新增。

---

## 5. 验证证据（这些是真实跑过的）

| 文档 | 内容 | 结果 |
|---|---|---|
| `docs/quality/03-e2e-results.md` | 旧业务浏览器 E2E + 接口断言 | 17 项 E2E + 14 项接口 |
| `docs/quality/04-report-flow.md` | 报告状态机规则对照 | 52 项断言 |
| `docs/quality/05-ai-pipeline.md` | AI 全链路 | 14 项浏览器 + 8 项报告 |

单测：Java 7 项（`mvn test`），Python 14 项（`PYTHONPATH=src python3 -m pytest tests/unit`）。
前端：2026-12-04 雾蓝重建后，21 个 Vitest 文件共 202 项测试、独立路由测试与生产构建通过。浏览器覆盖主管业务页面及表单、护理员本人任务、管理员系统概览和纯结构床位；真实发送两次护理助手问候并查看历史，完成流式回答与来源呈现检查。1440 × 960 桌面以及 390 × 844 的看板、档案与 AI 抽检无页面横向溢出。

本轮没有在浏览器提交报告审核、执行护理任务或写入知识文档；当前知识库列表为空，护理员当天任务为空，不能据此声称这些写入链路完成端到端验收。相关状态与交互有单元测试。重复演示护理员分配记录只做去重摘要及显式提示，保留原始记录，未删库。详细命令、部署与边界见第 14 份质量记录。

**重跑方式**：验证脚本在临时目录（未入库）。需要重建时按 `docs/quality/*.md` 里描述的场景重写，或用 README 的启动步骤手工验证。前端 CI 已入库（`.github/workflows/web.yml`），Java/Python/契约/镜像的 workflow 仍未建。

### 修复过的真实缺陷（接手时别再踩）

| # | 问题 | 修法 |
|---|---|---|
| 1 | Java `HttpClient` 默认 HTTP/2 升级，uvicorn 返回纯文本 `Invalid HTTP request` | 强制 `HttpClient.Version.HTTP_1_1` |
| 2 | Mongo 用同步 `MongoClient` 却 `await`，所有写操作静默失败 | 换 `AsyncMongoClient`，读游标用 `cursor.to_list()` |
| 3 | LangGraph state 有必填字段，`_coerce_state` 抛 TypeError | state 全部字段给默认值 |
| 4 | 图节点返回子集 + `isinstance` 判断失败，`final_state` 恒 None | 用 `stream_mode="values"` |
| 5 | 流式输出 `emitted` 未初始化，中途 UnboundLocalError | 删除无用变量 |
| 6 | 会话 ID 两侧各生成一次，对不上 | Java 生成后下发给 Python |
| 7 | 意图提示词太弱，「老人的护理等级」判成 knowledge | 补判据 + 关键词兜底 `_normalize_intent` |
| 8 | `needsInput` 被模型扩大理解为「资料不全」 | 提示词收紧为「仅 AI 读不出」 |
| 9 | 前端裸 Markdown（`##` `**` 原样显示） | marked + DOMPurify 渲染 |
| 10 | ECharts 在 `v-if` 容器尺寸为 0 时初始化，空白图 | `nextTick` 后初始化 + `ResizeObserver` |
| 11 | `/internal/**` 被 CSRF 拦截，回调 403 | `ignoringRequestMatchers("/internal/**")` |
| 12 | 同版本重复终态回调被重复写入结果 | 终态同版本一律 `IGNORED_DUPLICATE` |
| 13 | 管理员有 `facility:read`，能通过床位布局看到老人姓名 | 移除权限，新增纯结构接口 |
| 14 | 时间段正则放过 `25:00`，生成任务时才炸 | 真正 `LocalTime.parse` 校验 |

---

## 6. 下一阶段要做什么（按优先级）

### P0 — 有明确缺口，影响简历与可用性

1. **OCR**：PDF/图片附件现在只登记不解析，返回 `NEEDS_INPUT`。
   - 入口：`services/ai-service/src/zhiyi_ai/graphs/report/analyze.py` 的 `analyze()`
   - 需要：`parsers/pdf.py`（PyMuPDF 文本层）、`parsers/ocr.py`（PaddleOCR 或百炼 OCR 接口）
   - 设计约束：OCR 失败必须产生 warning 或 NEEDS_INPUT，**不能编造数值**
2. **SSE 断线恢复**：Python 已有 `chat_requests` 记录，但 Java 没暴露 `GET /requests/{clientRequestId}`。
   - 前端断线后应能查最终消息，而不是重复提交
3. **知识文档扩展格式**：已支持前端上传 UTF-8 的 `.md/.txt`，PDF/Word 解析待实现。

### P1 — 完善业务闭环

4. **入住评估**（`assessment` 模块完全空）：版本化表单 + 人工结论，需先确认机构实际表单
5. **审计查询**（`audit` 模块空）：`audit_event` 表已有，缺写入埋点与查询接口
6. **任务周期自动派发**：现在是主管手动按区间生成，`docs/01-scope.md` 明确第一版不做定时任务
7. **报告结果详情展示**：`ai_report_result` 表存了完整结果，前端只显示 summary，异常项未展示

### P2 — 工程质量

8. **CI**：没有流水线。至少应加 `mvn test` + `pytest` + `vue-tsc` + `vite build`
9. **Docker 实测**：业务四服务已在本机 Docker Desktop 实测通过；AI 服务
   （ai-service + mongodb）仍未在容器中启动过，尤其要确认 chromadb 依赖体积与启动耗时
10. **会话历史摘要压缩**：现在只截取最近 6 轮，长对话会丢上下文
11. **限流**：`platform/redis` 下计划有 `RateLimiter`，未实现；AI 问答无频率限制

### 明确不做（写进 scope 的排除项）

收费结算、药品库存、排班考勤、IoT 设备、电子病历、医院接口、移动端、自动生成并执行护理医嘱。

---

## 7. 给接手者的具体建议

**先读的顺序**：

1. `README.md` 的「已实现并验证」表
2. `docs/01-scope.md` — 业务边界
3. `docs/architecture/01-system.md` — 组件职责
4. `docs/quality/05-ai-pipeline.md` — AI 链路现状
5. 本文件

**改代码前的检查清单**：

- [ ] 新接口是否在 `PermissionChecker` 里校验了权限？
- [ ] 涉及老人数据的查询是否走 `ResidentAccessApi` 过滤范围？
- [ ] 跨模块调用是否只用了对方 `api` 包？
- [ ] 数据库改动是否是**新增**迁移文件？
- [ ] AI 相关失败路径是否明确降级而不是编造？
- [ ] 前端是否只访问 `/api/v1`，没有直连 Python？

**容易出错的地方**：

- `BedOccupancyQueryService` 是为了打破 facility ↔ admission 循环依赖而特意抽出来的，不要合并回去。
- `IdentitySeeder` 里管理员的权限列表**故意**不含 `resident:*` / `facility:read` / `report:*`。
- 申请权限变更会新建 `cache invalidation` 事件，改完别忘了 `events.publishEvent(...)`。
- Python 侧的 `_run_job` 有外层 try/except，异常不落地就是被吞了，查日志要看 `service.log`。

---

## 8. 简历待修订项

代码写完后需要对齐简历措辞：

| 简历现状 | 问题 | 建议 |
|---|---|---|
| 标题「基于 SpringBoot + LangGraph」 | 正文六条一次没提 LangGraph | 正文补一条：LangGraph 编排意图路由→检索/工具→引用校验 |
| 「Nginx 分流业务请求与 AI 流式对话」 | 实际是 Java 代理，与 `docs/architecture/01-system.md` 矛盾 | 改成「Java 网关统一鉴权后代理 AI 流式响应，Nginx 仅禁用缓冲」 |
| 「生产环境镜像交付」 | 没有生产环境 | 改「实现开发环境快速搭建与镜像化交付」 |
| 「Redis 缓存降低数据库压力」 | 太泛 | 补「按权限分键、TTL 抖动、事务提交后失效」 |

**不要在简历上写**：并发量、准确率、响应时间、上线规模、生产稳定性——都没有测量数据。

---

## 9. 环境与凭据

- 模型：阿里云百炼 OpenAI 兼容端点 `https://dashscope.aliyuncs.com/compatible-mode/v1`
  - 对话 `qwen4-max`（推理模型，流式时 `reasoning_content` 与正文分离）
  - 向量 `text-embedding-v4`，1024 维
- API Key 由用户提供，**不要写进仓库**。用环境变量 `ZYAI_LLM_API_KEY` / `ZYAI_EMBEDDING_API_KEY`。
- 内部服务令牌 `ZYAI_SERVICE_TOKEN` 默认 `local-dev-service-token`，生产必须换。

**生产前必做**：

- [ ] 换 MySQL / Redis / 内部服务令牌
- [ ] `ZYHH_SEED_ENABLED=false` 并删除演示账号
- [ ] HTTPS 部署时设 `ZYHH_SESSION_SECURE=true`
- [ ] 检查 `docs/03-decisions.md` 里所有「待业务确认」项

### 本次问答补充验证入口

`services/ai-service/tests/unit/test_chat_sources.py` 可用 unittest 运行；
`apps/admin-web/tests/unit/chat-sources.test.ts` 使用 Vitest 验证引用展示与 HTML 安全。
模型回答上限默认提高到 4096；`length` 终态会显示截断警告。

## 2026-12-04 前端动效补充

共享侧栏、路由、浮层、弹窗/抽屉、提示、图表与 AI 页面增加统一过渡，保留请求清理和焦点规则。21 文件 214 项测试、路由、格式、lint、构建通过；桌面/窄屏、减少动态效果及本地 web 部署验证见 `docs/quality/16-frontend-motion.md`。

## 2026-12-04 护理助手滚动与输入区修订

桌面对话改为固定工作区 + 单一消息滚动视口；输入框从欢迎态平滑下移并压缩到约 58px，多行输入自动增高且不遮挡回答。SSE 内容保留原文，展示层独立渐进输出；向上阅读/选文暂停跟随，显式回到底部恢复。详见 `docs/quality/18-ai-chat-interaction.md`。本轮不修改接口、业务权限、后端或数据库。

## 2026-12-04 登录品牌与玻璃主视觉

登录左侧采用 Three.js 医疗玻璃构图：解剖心脏、DNA 双螺旋、前景 ECG 光线和小胶囊。按用户最新要求移除最底部心跳说明与暂停动效按钮，前台可见时持续循环播放，扩大桌面主视觉占比但保持文字与表单可用；窄屏暂不纳入本轮验收。`ui/pages/auth/scene/anatomicalHeart.ts` 负责带起伏的连续不对称心室、厚玻璃圆唇开放血管和 10 条贴合曲面且逐渐收细的冠状血管；`careSculpture.ts` 负责 1.64 基础尺寸与细微双拍搏动、26 组成对 DNA 细杆的实例化绘制、光学材质、本地法线纹理与反射环境、镜头和资源释放。品牌使用用户选定的 A「柔弧 Z」字母标识 `BrandMark.vue`（深蓝 `#2466B3` / 浅蓝 `#84B9DE`、圆角线条），登录页与侧栏共用。

渲染模块动态导入，不使用外部模型／贴图；保留离屏／后台停止持续渲染、重新可见后继续播放、静态回退、上下文重建和卸载清理。SVG 回退也使用 DNA、解剖心脏与 ECG 构图。没有 API、权限、数据库变化，不展示真实医疗数据。2026-12-04 22:09 最新代码的格式、lint、230 项测试、路由及构建通过；浏览器和本地部署状态见 `docs/quality/17-login-glass-visual.md`。

## 2026-12-04 品牌方案确认

用户从四款参考图中选择 A「柔弧 Z」。登录页与侧栏共用图标已更新并部署到本地 18080 入口；26 项登录／导航测试、构建及桌面／收起导航／窄屏登录品牌检查通过。范围与截图见 `docs/quality/19-brand-soft-z.md`。

## 2026-12-04 登录右侧设计与桌面一屏布局

右侧增加玻璃登录卡、欢迎装饰、密码显示切换、三色演示角色卡及职责预览，沿用 `useLogin` 认证和权限跳转；选中状态跟随当前凭据，加载中防重复提交。按用户后续要求，两侧面板改为随桌面窗口高度适配，主视觉占剩余高度，收紧标题／卡片／间距，720px 及以上已测桌面窗口完整一屏展示，含行内错误。用户明确无需考虑窄屏。三角色已在 5173 实际登录到对应首页；详细验证及交付边界见 `docs/quality/20-login-workspace-polish.md`。

## 2026-12-04 无用代码与遗留数据清理

前端移除 Element Plus 旧标签元数据、未调用的知识状态适配器及任务/首页辅助逻辑；保留的 32 个 UI 源文件 SHA-256 与清理前一致。Java 移除 Lombok 依赖、闲置 import/常量/内部方法。Python 移除未使用依赖、配置字段和 10 个空包占位，实际图策略和完整 OpenAPI 不变。演示数据脚本移除死函数，并按原注释补上已有演示档案时退出的保护。

已备份并精确删除 Mongo 中退役知识导入实现的 7 条 `knowledge_ingestions` 记录；运行代码与当前源码均不再引用该集合。MySQL 未写入；发现的 50 条业务字段重复分配、8 条业务字段重复审核因带有不同记录时间而保留，待独立数据修复。实际页面、模型提示词、权限、公开接口和 V1–V9 迁移未变，未重建运行容器。测试和备份位置见 `docs/quality/21-unused-code-cleanup.md`。
