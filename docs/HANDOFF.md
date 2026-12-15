# 交接文档：智颐云护项目现状与后续工作

> 2026-12-15 更新。保留雾蓝主题与原登录页。V16 迁移、任务权限与操作记录、按角色统计、报告依据和知识库附件入口已在本地更新。当前范围与验证边界见 [本轮验收](quality/24-workbench.md)。后文的旧版本记录保留供追溯。


> 面向接手继续开发的人（或 Claude Code 会话）。读这一份就能开工，不需要翻聊天记录。
>
> 初始生成：2026-12-03；历史基线更新至 2026-12-05；当前范围见 2026-12-15 更新。当前实现与验证以 2026-12-15 更新和 `docs/quality/24-workbench.md` 为准；23 是 V14 历史验收；较早章节的数量与优先级保留作历史背景。

---

## 1. 项目是什么

「智颐云护」是养老机构管理平台。单机构，不面向多租户 SaaS。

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
# 表结构由 Flyway 在 Java 启动时自动迁移（V1–V16）

# 2. Redis / MongoDB
redis-server --port 6379
mongod --dbpath <数据目录> --port 27017

# 3. Python AI 服务（要先起，否则报告提交会失败）
cd services/ai-service
pip install -e .
export ZYAI_LLM_API_KEY=sk-your-dashscope-key
export ZYAI_EMBEDDING_API_KEY=$ZYAI_LLM_API_KEY
export ZYAI_JAVA_SERVICE_TOKEN='替换为内部服务令牌'
PYTHONPATH=src python3 -m uvicorn zhiyi_ai.main:app --port 8001

# 4. 前端构建并嵌入后端（同源访问，避免跨域）
cd apps/admin-web && npm install && npm run build
rm -rf ../services/business-api/src/main/resources/static
mkdir -p ../services/business-api/src/main/resources/static
cp -r dist/. ../services/business-api/src/main/resources/static/

# 5. Java（令牌与 Python 相同；grant 使用独立随机密钥）
export ZYHH_AI_SERVICE_TOKEN='替换为内部服务令牌'
export ZYHH_FILE_GRANT_SECRET='替换为至少32字符的独立随机密钥'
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
cp ../env/.env.example .env   # 填数据库口令、内部服务令牌、文件 grant 密钥和模型密钥
docker compose up -d --build
```

**注意**：2026-12-03 的业务四容器验收见 `docs/quality/04-docker-verification.md`；
2026-12-15 当前前端、Java、AI 源码产物在六服务验证栈重建并通过容器健康检查；实际三角色、工作台、审计和报告浏览器检查以及隔离合成业务验收见 `docs/quality/24-workbench.md`。真实模型、向量检索质量和进程崩溃恢复仍未覆盖。`ZYAI_SERVICE_TOKEN` 与 `ZYHH_FILE_GRANT_SECRET` 现在均为 Compose 必填项，文件 grant 密钥至少 32 字符且不得与服务令牌复用。

隔离验证栈用 `tools/ops/docker-verify.sh`，固定入口 `127.0.0.1:18080`。
默认只跑业务四服务；AI 服务在 `ai` profile 下，需要真实密钥：

```bash
ZYAI_LLM_API_KEY=sk-... bash tools/ops/docker-verify.sh --profile ai up -d
```

---

## 2026-12-05 后端可靠性更新（当前基线）

- **数据范围**：护理分配查询同时检查 `ACTIVE`、`start_date <= 当前日期`、`end_date IS NULL OR end_date >= 当前日期`，覆盖档案授权、分配查重和首页统计，未来/过期计划不再授权。
- **文件边界**：内部接口统一要求 `X-Service-Token`，公开附件按业务处理器鉴权。通用裸 fileId 内部下载已删除；知识和报告分别按不可变版本即时签发短期 HMAC `X-File-Grant`。报告 grant 绑定 report/revision/file/attempt/idempotencyKey/sha256，不持久化到 AI 作业。
- **聊天**：Mongo `chat_requests` 是权威状态，具备租约、心跳、fencing、终态 CAS 和恢复扫描。Java/前端已有最终结果恢复接口与断线查询，不调用模型、不回放 token。Redis Lua 固定窗口限流对同一 clientRequestId 原子去重，Redis 故障 fail-closed。
- **报告**：outbox 在短事务领取/finalize、事务外 HTTP；结果唯一坐标改为 `reportId + inputRevision + attempt + resultVersion`。Java 只发送手工输入、指标和完整附件描述符，Python 通过版本化授权下载。成功结果必须无 BLOCKING 告警，且每个当前附件都有摘要一致的 COMPLETE 来源；warnings/sourceReferences/modelMetadata 全链保存。主动对账复核当前坐标，旧 worker 和旧 revision 不得覆盖新结果。
- **文档与 OCR**：知识后端支持 PDF/DOCX 和 UTF-8 MD/TXT，文本大小/编码/字符上限在 Java 与 Python 双侧执行。报告 PDF 优先文本层，仅低文本/空文本页和图片进入本地 RapidOCR；OCR 子进程有硬超时、独立进程组和临时目录清理。管理端知识文件选择器仍只开放 MD/TXT，PDF/DOCX 页面接线待做。
- **审计与入住**：审计追加写入、三角色范围查询和代表性业务埋点已实现；退住前必须归档 ACTIVE 计划、完成或取消开放任务。退住、计划发布与任务批次共享老人行锁。`assessment` 仍需机构实际表单，不虚构官方模板或评分。

实际验证见第 5 节。本轮没有执行真实模型/Chroma E2E、最新六服务整栈重建或 kill/restart 崩溃演练；GitHub Actions 已配置但未取得在线运行结果。`integration` 空目录不为填目录重复搬迁代码，周期任务自动派发、多租户、MQ、家属端和自动医疗决策仍不在范围内。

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
2. 审核绑定 `(inputRevision, attempt, resultVersion, version)`，四个期望值均必填，任一不符返回 409 `VERSION_CONFLICT`。
3. `NEEDS_INPUT`（AI 读不出内容）≠ `NEEDS_MORE_INPUT`（主管要求补充资料）。
4. 回调按 `eventId` 去重；旧 attempt / 旧 revision / 低 resultVersion 一律 `IGNORED_STALE`。
5. 已 CONFIRMED 的结果，同版本回调不得重置为 PENDING。
6. 审核结论**不修改护理计划**，由主管在护理计划模块另行操作。
7. 结果表按 `(reportId, inputRevision, attempt, resultVersion)` 唯一定位；不同修订复用 a1/v1 也不会互相覆盖。
8. SUCCEEDED 必须通过附件来源完整性和摘要质量门；执行状态与审核状态始终分离。

### 3.4 并发与幂等

- 护理任务批量生成：按 `residentId` 排序 → Redis 锁（带 owner token，Lua 脚本释放）→ 事务内插入 → `dedup_key` 唯一约束兜底。锁过期也不会产生重复任务。
- 报告提交：outbox 表 `integration_submission` 与业务写入同事务；调度器用持久租约、owner + version fencing 条件领取，HTTP 在事务外执行，幂等键 `report:{id}:r{revision}:a{attempt}`。
- 会话：Mongo `chat_requests` 的 `(conversationId, clientRequestId)` 唯一索引 + `activeRequestId` 原子领取；worker 还需匹配 leaseOwner/fencingToken 才能写终态。
- AI 问答限流：Redis Lua 原子更新计数、窗口 TTL 和请求去重标记；恢复 GET 不扣额，DENIED 重试不反复增加计数。

---

## 4. 代码地图与完成度

### Java：`services/business-api`（164 个主代码文件，2026-12-05）

| 模块 | 文件 | 状态 | 说明 |
|---|---|---|---|
| `identity` | 14 | ✅ | 登录、会话、角色权限、种子账号 |
| `resident` | 10 | ✅ | 档案 CRUD、护理员分配、数据范围 |
| `facility` | 13 | ✅ | 楼栋/楼层/房间/床位、`/bed-structure` 纯结构接口 |
| `admission` | 10 | ✅ | 入住、转床、退住、`BedOccupancyQueryService`（打破循环依赖） |
| `careplan` | 9 | ✅ | 项目字典、计划草稿/发布/归档 |
| `caretask` | 8 | ✅ | 批量生成、状态流转、执行记录 |
| `dashboard` | 4 | ✅ | 统计聚合 + Redis 缓存（按角色分键、TTL 抖动） |
| `file` | 14 | ✅ | 私有卷、SHA-256、业务绑定、公开授权下载、版本化 HMAC grant |
| `aireport` | 29 | ✅ | 报告全流程、outbox 租约/fencing、主动对账、附件质量门 |
| `aichat` | 5 | ✅ | 会话管理、SSE 转发入口 |
| `knowledge` | 12 | ✅ | 文档/版本/PDF-DOCX/导入发布/版本化原件授权 |
| `assessment` | 0 | ❌ 空 | 入住评估，只有 README |
| `audit` | 6 | ✅ | 任务/档案受控追加事件、三角色范围查询；管理端已有筛选分页与变更抽屉 |
| `integration` | 0 | ❌ 空 | 只有 README，逻辑实际在 aireport |

### Python：`services/ai-service`（50 个源代码文件，2026-12-05）

| 目录 | 状态 | 内容 |
|---|---|---|
| `api/routes` | ✅ | health / chat / knowledge / reports |
| `application` | ✅ | 聊天/报告租约与恢复、知识导入、附件来源和持久作业 |
| `graphs/chat` | ✅ | `graph.py` `nodes.py` `state.py` `policies.py` |
| `graphs/report` | ✅ | `analyze.py`，接收已通过质量门的完整上下文 |
| `infrastructure` | ✅ | Mongo/Chroma/模型/Java HTTP、隔离 OCR 子进程 |
| `parsers` | ✅ | PDF 文本层、扫描页/图片 OCR、DOCX、MD/TXT、统一来源模型 |
| `callbacks` | ✅ | `java_callbacks.py`，持久投递、退避与恢复补偿 |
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
| `admissions` `assessments` | ❌ 空 | 无独立页面（入住操作在床位页完成）；入住评估规则待机构提供 |
| `audit` | ✅ | 操作记录查询；新操作追加写入，历史不会回填 |

### 数据库：16 个迁移（V1–V16）

V1–V9 为 identity / resident / facility+admission / care / idempotency+audit / file_object / ai_report / knowledge+chat / knowledge_auto_publish。
V10 增加审计 resident scope；V11 增加知识/报告输入摘要和报告结果扩展 JSON；V12 增加 outbox 租约；V13 把结果唯一键扩展为 report + inputRevision + attempt + resultVersion；V14 将报告摘要列扩至 5,000 字符，与 AI 契约一致。V15 增加逾期任务索引并移除主管的护理任务执行权限；V16 为退住未完成任务检查增加 `(resident_id,status,id)` 索引。V13 只对 outbox 能唯一确定修订的历史行回填，歧义历史行保留 NULL，不猜测。

**规则**：已应用的迁移不可改写，只新增。

---

## 5. 验证证据（这些是真实跑过的）

| 文档 | 内容 | 结果 |
|---|---|---|
| `docs/quality/03-e2e-results.md` | 旧业务浏览器 E2E + 接口断言 | 17 项 E2E + 14 项接口（历史基线） |
| `docs/quality/04-report-flow.md` | 报告状态机规则对照 | 52 项断言（历史基线） |
| `docs/quality/05-ai-pipeline.md` | AI 全链路 | 14 项浏览器 + 8 项报告（历史基线） |
| `docs/quality/23-backend-reliability.md` | 2026-12-05 后端与真实基础设施 | V14 历史验证 |
| `docs/quality/24-workbench.md` | 2026-12-15 当前主题、V16、权限、任务和管理端 | 当前验收 |

- Java：JDK 17 容器干净执行 `mvn clean package`，112 项通过，无失败、无错误，JAR 打包成功。
- Python：在临时真实 Mongo 7 上完整运行，120 项及 22 个子测试全部通过，无跳过；其中 3 项为真实 Mongo 恢复/fencing/旧结果补齐。
- Redis：真实 Redis 7 上原子并发、真实 TTL 和故障关闭 3 项通过。
- MySQL：V1→V14 全量迁移（历史验证至 V14，当前 V16 见 24）及报告 JSON/5,000 字符摘要/跨 revision 唯一坐标实测通过；带旧数据 V9→V13 升级为此前已通过路径，V14 只扩展摘要列。
- 报告前端：15 项报告测试和生产构建通过；浏览器实测审核请求带四个 expected 坐标。页面视觉未改。
- CI：`.github/workflows/backend.yml` 已配置 Java、真实 Redis、MySQL 迁移、Python、真实 Mongo 和运维测试；尚未实际在 GitHub Actions 在线运行。

前端历史验收仍以 `docs/quality/14–21` 为准。本轮没有做真实模型/Chroma E2E、最新六服务镜像整体验收或进程 kill/restart 演练，不能把上述单元/基础设施结果扩展解释为生产稳定性或医学正确率。独立审查 Workflow 若因网关错误失败，不计作审查通过。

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
| 15 | 未来/过期 ACTIVE 分配仍进入护理员数据范围 | 所有当前分配查询统一起止日期条件，并补越权回归测试 |
| 16 | 通用裸 fileId 内部下载绕过不可变版本授权 | 删除旁路，知识与报告使用独立版本化 grant/content |
| 17 | 结果唯一键缺 inputRevision，不同修订 a1/v1 可覆盖 | 新增 V13，按四元组定位；歧义历史数据不猜 revision |
| 18 | 文件 grant 有公开固定默认密钥 | 移除默认值，启动校验至少 32 字符，Compose 强制注入 |
| 19 | 旧报告无 terminalOutcome 时可能回调空摘要 | 只从坐标一致的可信结果恢复，否则 REVIEW_REQUIRED，不编造终态 |
| 20 | Mongo 默认 naive datetime 与 UTC aware 比较出错 | `AsyncMongoClient(..., tz_aware=True)`，真实恢复测试覆盖 |
| 21 | outbox 旧 owner 可结束新 owner 的领取 | owner + version + DELIVERING 条件 finalize，HTTP 放事务外 |
| 22 | 对账返回期间创建新修订会混入旧 remote 进度 | 远端调用后重读 latest，复核 job/revision/attempt，不一致只用本地视图 |
| 23 | MD/TXT 可绕过统一大小/编码上限 | Java 上传与 Python 导入双侧执行 UTF-8、512 KiB、200,000 字符限制 |
| 24 | 退住读取未使用行锁，测试与生产路径不一致 | `discharge` 使用 `admissionMapper.lockById` |
| 25 | 报告扩展 Java 字段默认映射到不存在的列 | 显式 `@TableField` 绑定 warnings_json/source_references_json/model_metadata_json，并做真实 MySQL 读写 |
| 26 | AI 摘要允许 5,000 字符，报告投影列只有 2,000 | 新增 V14 扩列，Java 不静默截断，真实 MySQL 验证 5,000 字符 |
| 27 | 旧 Mongo 结果行缺新坐标/摘要时 setOnInsert 不补齐 | 仅在可信旧结果恢复路径补缺失字段，真实 Mongo 验证原文不变 |
| 28 | 最早 20 个卡住作业饿死后续对账 | 按 ID 游标轮询活动报告，失败不占用永久名额 |

---

## 6. 下一阶段要做什么（按优先级）

> 以下为 2026-12-05 时的历史待办。PDF/DOCX 前端接入、报告依据展示和审计查询已在 2026-12-15 实现，不能再按旧状态执行。

### P0 — 当前版本的强验证

1. **整栈验收**：AI 验证镜像已重建并通过解析依赖导入、真实 Mongo 测试和独立容器健康检查；仍需用当前 Java、前端和 AI 镜像重建六服务，以合成数据完成知识 PDF/DOCX、报告附件/OCR、回调、审核和断线恢复 E2E。
2. **崩溃恢复演练**：分别在实际模型调用、终态 CAS 后、回调前后 kill/restart Python 和 Java，验证租约接管、fencing、outbox 重试与不重复投影。
3. **真实模型与 Chroma**：当前自动化不调用真实模型，也未覆盖最新 Chroma 检索 E2E；不能用 OCR 单元测试推断医学准确率。

### P1 — 完善业务闭环

4. **入住评估**：`assessment` 仍为空，需先取得机构实际表单、评分和人工结论规则。
5. **知识 PDF/DOCX 页面接线**：后端与契约已完成，管理端 `KnowledgeView.vue` 的文件选择器仍只有 `.md,.txt`，需同步页面、测试和浏览器验收。
6. **报告结果详情展示**：已按 report/revision/attempt/result/version 加载并核对指标、告警、来源与模型解析信息。
7. **审计页面**：已实现基础查询、分页、日期和编号过滤；后续可考虑将对象 ID 查询替换为权限安全的对象选择器。
8. **会话历史摘要压缩**：当前仍以最近若干轮为上下文，长对话摘要需单独设计和验证。

### P2 — 工程质量

9. **CI 在线验证**：后端 workflow 已入库，需在 GitHub Actions 实际运行并处理依赖体积、缓存和平台差异。
10. **更多真实 MySQL 并发测试**：迁移已实测，床位、护理任务、报告四元组唯一约束可继续补数据库集成测试和高并发验证。
11. **周期任务自动派发**：仍属第一版明确排除项；如需实现必须先变更 scope，不能顺手加入。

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
