<h1 align="center"><img src="docs/images/zhiyi-care.png" width="100%" alt="智颐云护 · Zhiyi Care · 养老机构管理与 AI 护理助手"></h1>

<p align="center">
  <a href="https://zhiyi-care-preview.app.workbuddy.host/?sharecode=MMNIONDMOM"><strong>在线体验</strong></a> ·
  <a href="#工作台实录">界面预览</a> ·
  <a href="#角色与流程">角色与流程</a> ·
  <a href="#本地启动">本地启动</a> ·
  <a href="#技术架构">技术架构</a> ·
  <a href="#验证记录">验证记录</a>
</p>
<p align="center">
  <a href="https://github.com/evan-cod/zhiyicare/actions/workflows/web.yml"><img alt="前端检查" src="https://github.com/evan-cod/zhiyicare/actions/workflows/web.yml/badge.svg?branch=main"></a>
  <a href="https://github.com/evan-cod/zhiyicare/actions/workflows/backend.yml"><img alt="后端检查" src="https://github.com/evan-cod/zhiyicare/actions/workflows/backend.yml/badge.svg?branch=main"></a>
</p>

**智颐云护（Zhiyi Care）** 是面向单家养老机构的护理管理平台。护理主管可以从床位图办理入住、制定护理计划、分派任务，再从工作台跟进逾期事项和待审报告。护理员在自己的任务清单里记录执行结果，也可以向护理助手查阅操作规范。

> **第一次体验**　打开[在线演示](https://zhiyi-care-preview.app.workbuddy.host/?sharecode=MMNIONDMOM)，选择「护理主管」查看全机构安排，再换成「护理员」对照个人任务。演示站使用合成数据，操作不保存，问答离线运行。下方实录来自本地新版，部分功能可能尚未同步到演示站。

## 工作台实录

主管可以在七日趋势图中切换任务总量与完成量，点选某一天查看明细，再切换楼栋查看床位使用情况。

[![护理主管工作台实录，展示七日趋势、柱线切换和分楼栋入住率](docs/images/workbench.gif)](docs/images/dashboard.png)

[查看完整静态首页](docs/images/dashboard.png) · 下方截图均可点击放大，展示数据均为合成数据。

| [角色登录](docs/images/demo-login.png) | [护理助手](docs/images/assistant.png) |
| :--- | :--- |
| [![在线演示的登录页与三种角色入口](docs/images/demo-login.png)](docs/images/demo-login.png) | [![护理助手的知识、档案与任务提问入口](docs/images/assistant.png)](docs/images/assistant.png) |
| **[三维床位](docs/images/beds.png)** | **[系统概览](docs/images/system.png)** |
| [![按楼栋和楼层切换的三维房间与床位示意图](docs/images/beds.png)](docs/images/beds.png) | [![管理员可见的启用账号、楼栋、床位与知识统计](docs/images/system.png)](docs/images/system.png) |

## 角色与流程

| 角色 | 从哪里开始 | 可以做什么 | 权限边界 |
| --- | --- | --- | --- |
| 护理主管 | 首页概览 | 查看入住率和逾期任务，管理档案、入住与护理计划，改派任务、审核报告 | 不能代替护理员执行任务 |
| 护理员 | 我的任务 | 查看当前分配的老人，开始、完成任务并记录结果，查询护理知识 | 不可查看未分配老人的资料，不能发布计划或审核报告 |
| 管理员 | 系统概览 | 查看资源数量，维护楼栋、房间、床位结构与知识库 | 不显示入住人、老人档案、体检报告或护理问答 |

### 从入住到交班

1. **安排床位**　主管建档后，在平面图或 3D 空间中定位楼层、房间和空床，办理入住或转床。三维布局用于示意，床位状态来自业务接口。
2. **分派与执行**　主管发布计划，按日期批量生成任务。护理员在「我的任务」填写结果，主管可跨日查找逾期事项。任务改派、更正和退住等操作按权限留有记录。
3. **核对退住条件**　如果仍有生效中的护理计划或未处理的任务，系统会阻止退住。主管先归档计划，再核对任务是否已完成或取消。

### AI 回答和报告如何核对

| 使用场景 | 系统处理方式 | 人员如何核对 |
| --- | --- | --- |
| 护理知识问答 | 从已发布的 PDF、DOCX、Markdown 和 TXT 文档检索片段，区分文档依据与通用知识 | 展开回答中的引用，查看文档版本、章节与原文。检索失败和没有匹配内容会分别提示 |
| 业务查询 | 由 Java 按当前账号的授权范围查询，Python 负责问答编排，浏览器逐段接收回复 | 查询失败时不猜测业务事实。断线后可查询最终结果，避免重复调用模型 |
| 体检报告 | 优先读取 PDF 文本，扫描页和图片走本地 OCR。处理结果关联输入修订、分析次数、结果版本和附件来源 | 主管对照原始材料，选择确认、驳回或要求补充。审核结果不会自动修改护理计划 |

AI 输出仅供人工复核，不用于自动诊断、开具医嘱或替代专业判断。

## 本地启动

**先体验护理业务**。准备 Git、Python 3 和支持 `!override` 的 Docker Compose。以下命令适用于 macOS 或 Linux，首次运行会为本地环境生成独立随机值，不覆盖已有配置。默认只启动 Web、Java、MySQL 和 Redis，无需模型密钥。

```bash
git clone https://github.com/evan-cod/zhiyicare.git
cd zhiyicare
python3 - <<'PY'
from pathlib import Path
import os, secrets

path = Path('.local/docker-verify.env')
path.parent.mkdir(exist_ok=True)
if not path.exists():
    keys = ('MYSQL_ROOT_PASSWORD', 'REDIS_PASSWORD', 'MONGO_INITDB_ROOT_PASSWORD',
            'ZYAI_SERVICE_TOKEN', 'ZYHH_FILE_GRANT_SECRET')
    with os.fdopen(os.open(path, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600), 'w') as f:
        for key in keys:
            f.write(f'{key}={secrets.token_hex(32)}\n')
PY
bash tools/ops/docker-verify.sh up -d --build --wait --wait-timeout 180
```

打开 [本地工作台](http://127.0.0.1:18080)，点击演示角色卡填入账号，再点「进入工作台」。首次启动会创建演示账号，空库没有截图中的照护记录。仅在独立的本地演示库中，可用 `python3 tools/ops/verify-docker.py seed` 创建一组合成验收数据。

<details>
<summary><strong>启用 AI、检查服务和停止环境</strong></summary>

在 `.local/docker-verify.env` 中填写 `ZYAI_LLM_API_KEY`。嵌入模型默认复用该密钥，使用不同凭据时另设 `ZYAI_EMBEDDING_API_KEY`。已有旧环境需先按[部署说明](deploy/compose/README.md)检查必填变量，并保留原数据库口令。

```bash
bash tools/ops/docker-verify.sh --profile ai up -d --build --wait --wait-timeout 180
bash tools/ops/docker-verify.sh --profile ai ps
```

启用后会增加 FastAPI 和 MongoDB。模型和嵌入服务可能产生费用，请仅使用合成或脱敏材料。结束体验时运行 `bash tools/ops/docker-verify.sh --profile ai stop`，保留本地数据卷。

普通 Compose 使用独立的 `deploy/compose/.env`，默认端口为 `8080`。两种启动方式的配置文件不会自动同步。请勿把演示账号和默认配置直接用于公网服务。

</details>

## 技术架构

[入住与任务](#入住与任务) · [护理助手](#护理助手) · [报告审核](#报告审核) · [部署配置](deploy/compose/docker-compose.yml)

浏览器通过 Nginx 访问同源 `/api/v1` 接口。**Java 负责业务权限和 MySQL 写入，Python 负责知识检索、问答与报告分析。** 护理员向助手查询任务时，Python 也要通过 Java 按当前账号的权限取数。

<a href="docs/images/system-architecture.svg">
  <picture>
    <source media="(max-width: 680px)" srcset="docs/images/system-architecture-mobile.svg">
    <img src="docs/images/system-architecture.svg" width="100%" alt="Vue 经 Nginx 进入 Java 业务服务。Java 管理 MySQL、Redis 和私有原件，Python 使用 MongoDB、Chroma 和外部模型。两个服务之间分别传递分析请求、授权查询和处理结果。">
  </picture>
</a>

<details>
<summary><strong>角色与数据范围</strong> · 同样 5 条任务操作记录，三种角色各能看到几条？</summary>

<a href="docs/images/access-scope.svg">
  <picture>
    <source media="(max-width: 680px)" srcset="docs/images/access-scope-mobile.svg">
    <img src="docs/images/access-scope.svg" width="100%" alt="在一次合成数据验收中，护理主管看到这组任务的全部 5 条操作，护理员看到本人执行的 2 条，管理员看到 0 条。">
  </picture>
</a>

这是[一次合成数据验收](docs/quality/24-workbench.md)的结果。护理员只能查询本人对当前分配老人所做的操作。撤销分配后，这组记录对该护理员也不再可见。管理员仍可查看权限范围内的系统与设施记录。

工作台先确定数据范围，再读取 Redis 缓存。护理员的缓存键包含日期、账号和当前分配的老人集合摘要。分配一变，旧缓存键就不再匹配。管理员的系统概览走独立查询，只汇总启用账号、楼栋、床位和已发布文档。

[角色权限](services/business-api/src/main/java/com/hexiao/zhiyiyunhu/modules/identity/infrastructure/IdentitySeeder.java) · [有效分配](services/business-api/src/main/java/com/hexiao/zhiyiyunhu/modules/resident/infrastructure/ResidentAssignmentMapper.java) · [看板查询](services/business-api/src/main/java/com/hexiao/zhiyiyunhu/modules/dashboard/application/DashboardService.java) · [审计范围](services/business-api/src/main/java/com/hexiao/zhiyiyunhu/modules/audit/application/AuditService.java)

</details>

### 入住与任务

一位老人从入住到退住，哪些操作能继续，哪些必须先处理冲突？下图按业务顺序列出每一步的处理条件和例外情况。

<a href="docs/images/care-workflow.svg">
  <picture>
    <source media="(max-width: 680px)" srcset="docs/images/care-workflow-mobile.svg">
    <img src="docs/images/care-workflow.svg" width="100%" alt="入住或转床检查目标床位，计划发布检查项目和护理分配，批量生成任务时去重，执行结果可以追加更正。仍有生效计划或未完成任务时不能退住。">
  </picture>
</a>

<details>
<summary><strong>重复派单与任务更正</strong> · 主管重复点击生成，护理员填错结果，分别如何处理？</summary>

| 发生了什么 | 系统如何处理 |
| --- | --- |
| 两人同时选择同一张空床 | 同一位老人只能占一张床，同一张床也只能有一位在住老人。并发写入发生冲突时，后一次操作提示刷新，已成功的入住关系保留。 |
| 同一计划连续生成两次 | 先按老人获取 Redis 锁，事务内复核在册状态和护理计划。相同老人、项目和执行时间窗对应同一个 MySQL 唯一键，重复项计入已有任务。 |
| 任务需要换人或取消 | 主管可将未完成任务改派给当前负责该老人的其他护理员。待执行或执行中的任务可以取消，已取消任务在老人仍在册时可以重开。 |
| 任务完成后发现记录有误 | 主管追加更正，保留原始执行记录。若两人同时修改任务状态，版本冲突会提示刷新。 |
| 退住时仍有任务未处理 | 先归档生效计划，再完成或取消剩余任务。通过检查后，在同一事务中释放床位、更新老人状态并写入退住记录。 |

[入住与退住](services/business-api/src/main/java/com/hexiao/zhiyiyunhu/modules/admission/application/AdmissionService.java) · [生成与执行任务](services/business-api/src/main/java/com/hexiao/zhiyiyunhu/modules/caretask/application/CareTaskService.java) · [任务锁](services/business-api/src/main/java/com/hexiao/zhiyiyunhu/platform/redis/ResidentTaskLock.java) · [唯一约束](services/business-api/src/main/resources/db/migration/V4__care.sql)

</details>

### 护理助手

“交班记录有哪些要求？”要查机构文档。“今天有几项待办？”要查授权数据。两者一起问时，LangGraph 先检索规范，再查询任务统计，回答中区分制度依据和业务事实。

<a href="docs/images/assistant-routing.svg">
  <picture>
    <source media="(max-width: 680px)" srcset="docs/images/assistant-routing-mobile.svg">
    <img src="docs/images/assistant-routing.svg" width="100%" alt="提问先校验权限、会话和请求标识，再区分知识、业务和混合问题。没有匹配的文档可以提供通用知识，未取得授权数据时不能估算业务数字。">
  </picture>
</a>

[问题分类](services/ai-service/src/zhiyi_ai/graphs/chat/graph.py) · [回答与引用校验](services/ai-service/src/zhiyi_ai/graphs/chat/nodes.py) · [业务工具清单](services/ai-service/src/zhiyi_ai/tools/business_tools.py) · [任务查询范围](services/business-api/src/main/java/com/hexiao/zhiyiyunhu/modules/caretask/controller/internal/CareTaskToolController.java)

<details>
<summary><strong>知识库与引用</strong> · 文档上传后，什么时候能被助手引用？</summary>

<a href="docs/images/knowledge-index.svg">
  <picture>
    <source media="(max-width: 680px)" srcset="docs/images/knowledge-index-mobile.svg">
    <img src="docs/images/knowledge-index.svg" width="100%" alt="在线正文、文本文件、可搜索的 PDF 和 DOCX 按格式解析，经分块和向量化后写入 Chroma。仅当前已发布、索引就绪且有片段的版本可检索。">
  </picture>
</a>

**索引就绪和发布是两件事。** Java 保存文档与版本，Python 按章节和段落切分正文，把片段和向量写入 Chroma。启用自动发布时，索引就绪后会切换当前发布版本。已退役的版本退出新问答的检索范围。

若知识库的 PDF 有页面缺少文本层，导入会提示改用可搜索的文件。体检报告有单独的解析流程，扫描页可以进入本地 OCR。两处的文件要求不同。

[版本发布](services/business-api/src/main/java/com/hexiao/zhiyiyunhu/modules/knowledge/application/KnowledgeService.java) · [文档导入与索引恢复](services/ai-service/src/zhiyi_ai/application/knowledge_ingest.py) · [分块规则](services/ai-service/src/zhiyi_ai/parsers/chunker.py) · [向量检索](services/ai-service/src/zhiyi_ai/infrastructure/chroma/store.py)

</details>

<details>
<summary><strong>流式回复与断线恢复</strong> · 看到一半断网，还能找回完整回答吗？</summary>

<a href="docs/images/stream-recovery.svg">
  <picture>
    <source media="(max-width: 680px)" srcset="docs/images/stream-recovery-mobile.svg">
    <img src="docs/images/stream-recovery.svg" width="100%" alt="SSE 依次传递受理、进度、正文、可选引用和结束事件。连接中断后按原请求标识查询，只有已完成并保存的回答可以读回。">
  </picture>
</a>

前端按会话和 `clientRequestId` 查询原请求。只有服务端已完成并保存的消息才能从历史中读回。查询不会重新调用模型，也不会逐字回放未保存的片段。请求若已中断，当前页看到的部分正文可能不会保留。

[Nginx 代理](apps/admin-web/nginx.conf) · [Java 流式转发](services/business-api/src/main/java/com/hexiao/zhiyiyunhu/platform/ai/AiStreamProxy.java) · [消息保存](services/ai-service/src/zhiyi_ai/application/chat_service.py) · [前端恢复](apps/admin-web/src/features/ai-workbench/composables/useAiChat.ts)

</details>

### 报告审核

**分析完成后，仍需护理主管审核。** Java 冻结本次输入，在同一事务中登记待投递任务。Python 按版本申请短期文件授权，核对附件摘要，优先读取 PDF 文本，对扫描页和图片按需执行本地 OCR。

<a href="docs/images/report-review.svg">
  <picture>
    <source media="(max-width: 680px)" srcset="docs/images/report-review-mobile.svg">
    <img src="docs/images/report-review.svg" width="100%" alt="分析阶段区分需要补充资料、成功和失败或取消。只有当前成功结果通过来源校验后才待审。主管可以确认、驳回或说明需补充的内容。">
  </picture>
</a>

<details>
<summary><strong>版本与回调</strong> · 一份报告重试、补件或收到迟到结果时会发生什么？</summary>

以第 1 版材料的第 1 次分析为例，下列情况分别决定下一步如何操作。

- **执行失败或已取消**　重试沿用第 1 版材料，分析次数变为第 2 次。第 1 次迟到的结果不能覆盖本次分析。
- **系统提示资料不足**（`NEEDS_INPUT`）　本轮不进入人工审核。补件后创建第 2 版草稿，再提交分析。
- **主管要求补充**（`NEEDS_MORE_INPUT`）　主管已读过第 1 版结果，必须写明还缺哪些材料。系统保留这次审核记录，补件后提交新修订。
- **同一结果重复回传**　Java 按事件标识和结果版本去重。迟到的回调不会重置已有的审核结论。
- **回调暂时未送达**　Python 对临时错误重试，Java 也会主动核对当前作业状态。补回的结果仍要经过版本和来源校验。

主管提交审核决定时，系统同时核对输入修订号、分析次数、结果版本和报告版本。旧页面的审核操作若与当前状态冲突，需要刷新后重新核对。

[提交与复核](services/business-api/src/main/java/com/hexiao/zhiyiyunhu/modules/aireport/application/ReportService.java) · [来源提取](services/ai-service/src/zhiyi_ai/application/report_sources.py) · [回调重试](services/ai-service/src/zhiyi_ai/callbacks/java_callbacks.py) · [主动对账](services/business-api/src/main/java/com/hexiao/zhiyiyunhu/modules/aireport/application/ReportReconciliationService.java) · [结果校验](services/business-api/src/main/java/com/hexiao/zhiyiyunhu/modules/aireport/application/ReportCallbackService.java)

</details>

**源码导航**　[管理端](apps/admin-web/) · [界面组件](apps/admin-web/src/ui/) · [Java 业务服务](services/business-api/) · [数据库迁移](services/business-api/src/main/resources/db/migration/) · [Python AI 服务](services/ai-service/) · [问答编排](services/ai-service/src/zhiyi_ai/graphs/chat/graph.py)

**接口约定**　[公共接口](contracts/public/) · [内部接口](contracts/internal/) · [流式事件](contracts/events/) · [报告结构](contracts/schemas/)

## 验证记录

<details>
<summary><strong>已实现并验证</strong> · 2026-12-15 本地复验与测试入口</summary>

| 模块 | 复验结果 | 对应测试 |
| --- | --- | --- |
| Vue 管理端 | 26 个文件共 255 项测试，独立路由测试 1 项，格式、静态检查、类型检查与生产构建均通过 | [页面与交互测试](apps/admin-web/tests/unit/) |
| Java 业务服务 | JDK 17 下 133 项单元测试通过，JAR 打包成功 | [权限、状态流转与报告核对](services/business-api/src/test/java/com/hexiao/zhiyiyunhu/unit/) |
| Python AI 服务 | 125 项单元测试通过，另有 28 个子测试通过，未调用外部模型 | [解析、来源与恢复](services/ai-service/tests/unit/) |
| 运维与部署 | 4 项演示数据工具测试通过。以临时配置校验默认四服务和启用 AI 后的六服务组合 | [运维工具](tools/ops/) · [Compose 配置](deploy/compose/) |

本次复验未重建运行中的服务。前端构建仍提示按需加载的 Three.js 分包大于 500 kB。各次验收的代码范围不同，测试数量以对应记录为准。

</details>

| 记录 | 验证了什么 |
| --- | --- |
| [前端交互与图表](docs/quality/25-interactions.md) | 三种角色的桌面与窄屏页面、图表联动、键盘操作和减少动态效果 |
| [工作台与权限](docs/quality/24-workbench.md) | V16 数据库迁移、跨日任务、退住限制、角色统计与操作记录范围 |
| [后端可靠性](docs/quality/23-backend-reliability.md) | 合成文档解析、报告回调、任务恢复，以及 MySQL、Redis 和 MongoDB 集成测试 |

[查看自动检查](https://github.com/evan-cod/zhiyicare/actions) · [部署与持久化](deploy/compose/README.md) · [开发交接](docs/HANDOFF.md) · [设计决策](docs/03-decisions.md)

上述验收使用本地或隔离环境。合成样例不能证明真实报告的识别准确率、模型回答质量或生产环境可靠性。入住评估表单和周期任务自动派发仍待完善。
