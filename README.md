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

智颐云护采用 **Vue 3 管理端、Java 模块化单体和独立的 Python AI 服务**。在完整的 Docker Compose 环境中，只有 Nginx 对外开放端口。浏览器从同源 `/api/v1` 进入，普通业务请求和 AI 提问都先经过 Java 鉴权。

<a href="docs/images/system-architecture.svg">
  <picture>
    <source media="(max-width: 680px)" srcset="docs/images/system-architecture-mobile.svg">
    <img src="docs/images/system-architecture.svg" width="100%" alt="系统架构。Vue 通过 Nginx 访问 Spring Boot。Java 管理 MySQL、Redis 和私有文件卷。Python 通过 Java 查询业务数据，使用 MongoDB、Chroma 和外部模型处理问答与报告。">
  </picture>
</a>

**蓝色是护理业务，紫色是 AI 处理。** Java 是 MySQL 业务数据的唯一写入方。Python 需要查询今日任务时，会带上当前用户的身份请求 Java。需要读取报告原件时，它会申请绑定附件和版本的短期授权。

[放大总览图](docs/images/system-architecture.svg) · [查看六服务部署配置](deploy/compose/docker-compose.yml) · [查看前端代理规则](apps/admin-web/nginx.conf)

### 护理助手如何找到回答依据？

“交班记录有哪些要求？”需要查阅已发布的机构文档。“我今天还有几项待执行任务？”需要查询当前账号能看到的任务。遇到同时涉及两者的问题，LangGraph 会先检索文档，再查询业务数据。

<a href="docs/images/assistant-routing.svg">
  <picture>
    <source media="(max-width: 680px)" srcset="docs/images/assistant-routing-mobile.svg">
    <img src="docs/images/assistant-routing.svg" width="100%" alt="护理知识按已发布文档版本检索，今日任务通过 Java 按账号权限统计。回答经 SSE 分段返回，引用可核对原文。">
  </picture>
</a>

- **没有匹配的文档时**，助手可以提供通用知识，不能编造引用。检索服务故障时，页面会单独提示。
- **查不到授权业务数据时**，助手会说明无法确认，不会用模型估算任务数。流式连接中断后，前端按 `clientRequestId` 查询状态，若请求已完成，就读取保存的回答。

### 体检报告如何进入人工审核？

Java 在同一事务里更新报告状态、写入待投递记录。后台再把任务交给 Python，页面无需等待整个分析过程。Python 先读取 PDF 文本，对扫描页和图片按需在本地执行 OCR，只有来源资料准备好后才调用分析模型。

<a href="docs/images/report-review.svg">
  <picture>
    <source media="(max-width: 680px)" srcset="docs/images/report-review-mobile.svg">
    <img src="docs/images/report-review.svg" width="100%" alt="报告提交、解析与分析、结果回调、版本与来源校验、主管人工复核。资料无法可靠识别时提示补充，本轮不进入待审核。">
  </picture>
</a>

**分析完成和主管确认是两个独立状态。** Java 会忽略旧版本回调，并核对附件来源与摘要。主管提交审核时，系统再次比对输入修订号、分析次数、结果版本和报告版本，防止把旧页面上的决定应用到新结果。

<details>
<summary><strong>展开实现细节</strong> · 任务防重、流式回复与报告补偿</summary>

| 场景 | 系统如何处理 | 对照源码 |
| --- | --- | --- |
| 同一批护理任务被重复提交 | 先按老人获取 Redis 锁，事务内复核在册状态与计划。MySQL 用老人、护理项目和执行时段生成的唯一键拦截重复任务。 | [生成任务](services/business-api/src/main/java/com/hexiao/zhiyiyunhu/modules/caretask/application/CareTaskService.java) · [唯一约束](services/business-api/src/main/resources/db/migration/V4__care.sql) |
| 护理员和主管询问同一个任务问题 | Python 只调用白名单工具。Java 重新读取账号和权限，主管查询全机构，护理员按本人负责的任务统计。 | [工具清单](services/ai-service/src/zhiyi_ai/tools/business_tools.py) · [范围过滤](services/business-api/src/main/java/com/hexiao/zhiyiyunhu/modules/caretask/controller/internal/CareTaskToolController.java) |
| 回答传输中断 | Java 转发 SSE，Nginx 关闭流式缓冲。恢复查询读取已保存的最终消息，不重新发起同一个模型请求。 | [流式代理](services/business-api/src/main/java/com/hexiao/zhiyiyunhu/platform/ai/AiStreamProxy.java) · [前端恢复](apps/admin-web/src/features/ai-workbench/composables/useAiChat.ts) |
| 报告回调延迟或重复到达 | Python 持久化回调并重试临时错误。Java 可主动查询作业状态，对补回的结果执行同样的版本和来源校验。 | [回调重试](services/ai-service/src/zhiyi_ai/callbacks/java_callbacks.py) · [主动对账](services/business-api/src/main/java/com/hexiao/zhiyiyunhu/modules/aireport/application/ReportReconciliationService.java) · [结果校验](services/business-api/src/main/java/com/hexiao/zhiyiyunhu/modules/aireport/application/ReportCallbackService.java) |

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
