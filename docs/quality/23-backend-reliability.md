# 后端可靠性与文档解析验证记录（2026-12-05）

## 范围

本轮实现并检查：当前有效护理分配边界、退住行锁、追加审计与角色查询、聊天租约/fencing/恢复和 Redis 限流、报告 outbox/主动对账/结果坐标/附件质量门、知识与报告版本化文件授权、PDF/DOCX 和本地 OCR，以及后端 CI 配置。

全部测试使用合成数据。没有写入真实老人档案、真实报告、生产日志或凭据；未创建 Git commit。

## 当前实际结果

| 验证 | 环境 | 结果 |
|---|---|---|
| Java 全量测试与打包 | `maven:3.9-eclipse-temurin-17`，干净 `mvn clean package` | 112 项通过，0 失败、0 错误；164 个主代码文件可编译，Spring Boot JAR 打包成功 |
| Python 全量测试 | Python 3.12 验证环境 + 临时真实 Mongo 7 | 单次 120 项通过、22 个子测试通过，包含 3 项真实 Mongo，无跳过 |
| Redis 集成 | 隔离 Compose 网络中的 Redis 7 | 3 项通过：20 路同请求只计数一次、DENIED 不重复计数、真实 TTL、新窗口、故障关闭 |
| Mongo 集成 | 重建的 Python 3.11 AI 镜像 + 隔离 Mongo 7 | 3 项通过：聊天恢复、报告原子 claim/fencing、旧结果缺失坐标与摘要补齐 |
| MySQL 迁移与持久化 | 临时 MySQL 8、`ReportMigrationMySQLIT` | 空库 V1→V14 成功；真实读写三个 JSON 列、5,000 字符摘要和不同 revision 的同序号结果。带旧数据 V9→V13 升级此前输出 `MIGRATION_OK` |
| 报告前端 | Vitest、生产构建、既有验证页面 | 15 项报告测试及构建通过；审核请求包含 expectedRevision/Attempt/ResultVersion/Version |
| AI 镜像构建 | 当前 `services/ai-service/Dockerfile` | 首次因构建环境 DNS 失败；重试成功，并完成上述导入与 Mongo 运行验证 |
| AI 容器 lifespan 与健康 | 新 AI 镜像、独立 Mongo 数据库、临时 Chroma 目录 | `/health` 返回 status/mongo/chroma 均 UP；未调用模型，临时数据库和容器已清理 |
| Python 3.11 镜像单测兼容 | 重建 AI 镜像，逐个运行 12 个标准库 unittest 文件 | 全部 OK；唯一需要 pytest 包的恢复模块由上述 Python 3.12 全量覆盖 |
| 运维脚本测试 | 本机 Python 标准库 unittest | 4 项通过，与后端 CI 的 operations job 对应 |
| Compose 与补丁格式 | 示例环境执行 `docker compose config -q`；`git diff --check` | 均通过，无输出 |

最终一次 Python 全量已显式设置临时 `ZYAI_TEST_MONGO_URI`，因此 120 项全部实际执行且无跳过。OCR 测试使用本地解析/OCR 依赖，未调用外部模型。

## 执行命令

Java 全量：

```bash
docker run --rm -v /Users/evan/Documents/zhiyiyunhu/services/business-api:/workspace -v /Users/evan/.m2:/root/.m2 -w /workspace maven:3.9-eclipse-temurin-17 mvn -q clean package
```

Python 全量：

```bash
ZYAI_TEST_MONGO_URI="mongodb://<临时本机地址>/" /tmp/zhiyiyunhu-ai-verify/bin/python -m pytest -q /Users/evan/Documents/zhiyiyunhu/services/ai-service/tests --rootdir=/Users/evan/Documents/zhiyiyunhu/services/ai-service
```

真实 Redis 使用相同 JDK 17 Maven 镜像，在 `zhiyiyunhu-verify_backend` 网络设置 `ZYHH_TEST_REDIS_HOST=redis` 和从既有测试环境读取的密码，执行：

```bash
mvn -o -q -Dtest=RateLimiterRedisIT test
```

真实 Mongo 使用仅绑定 `127.0.0.1` 随机端口的临时 `mongo:7.0`，健康后执行：

```bash
ZYAI_TEST_MONGO_URI="mongodb://<临时本机地址>/" /tmp/zhiyiyunhu-ai-verify/bin/python -m pytest -q /Users/evan/Documents/zhiyiyunhu/services/ai-service/tests/integration/test_mongo_recovery.py --rootdir=/Users/evan/Documents/zhiyiyunhu/services/ai-service
```

测试结束已停止并自动删除临时容器。重建镜像内又以标准库 unittest 运行当前同一文件，最终一次只挂载 tests、不挂载 src，直接验证镜像内置代码，3 项均输出 `OK`。凭据只通过 shell 变量在隔离测试环境传递，未写入本文。

真实 MySQL 在隔离网络的临时 `mysql:8.0` 中执行 `mvn -Dtest=ReportMigrationMySQLIT test`，Flyway 日志确认 14 个迁移全部应用，测试结束后容器已删除。

镜像重建：

```bash
docker build -t zhiyiyunhu-verify-ai-service:latest /Users/evan/Documents/zhiyiyunhu/services/ai-service
```

## 关键回归覆盖

- 未来/过期 ACTIVE 分配不授权；当前有效分配仍可用于护理员查询。
- 报告提交体只有作业坐标、完整手工输入、指标和文件描述符，不含 residentName、binaryFiles、内联附件或持久 grant。
- 附件快照 sha 缺失/变化拒绝提交；grant 跨报告、revision、attempt、file 或幂等键不能使用。
- 不同 revision 的 a1/v1 结果分别定位；旧 revision、取消后迟到结果和已审核版本不得覆盖当前结果。
- SUCCEEDED 带 BLOCKING、缺 COMPLETE 来源、额外/重复来源或 sha 不符时不能进入 PENDING；warnings/sourceReferences/modelMetadata 在即时回调和主动对账中均保留。
- 对账期间创建新 revision 不使用旧 remote 进度；旧终态缺 terminalOutcome 时只恢复可信原结果，否则 REVIEW_REQUIRED，不发送空摘要。
- Mongo 使用 `tz_aware=True`，真实恢复测试确认到期时间和 fencing 可运行。
- 独立审查发现的三个 JSON 字段列名错配已修复，真实 MySQL 读写 `warnings_json/source_references_json/model_metadata_json` 成功。
- 报告摘要列通过新增 V14 扩至 5,000 字符，Java 不截断完整摘要；真实 MySQL `CHAR_LENGTH` 验证为 5,000。
- 旧 Mongo 结果行只补缺失的新坐标/摘要，原结果正文保持不变；真实 Mongo 覆盖。
- 活动报告按 ID 游标轮询，对账测试验证第 21 个作业不会被前 20 个卡住作业饿死。

## 独立审查结果

重试的 runtime-contract 分支返回四项发现：JSON 列名错配、摘要列长度不一致、旧 Mongo 结果不补坐标/摘要、固定前 20 条对账导致饿死。主线逐项确认原实现可复现后完成修复；对抗验证在当前修复代码上不再复现前三类 Java 问题和轮询饿死问题，旧 Mongo 路径则由真实 Mongo 集成测试直接通过。并发审查分支及一个旧结果验证分支因长时间无结果被终止，没有形成额外结论，不能据此宣称“所有并发问题均已排除”。

## 未覆盖与限制

- 尚未用当前全部镜像重建六服务并完成合成数据端到端验收；AI 镜像单项构建和运行验证不等于整栈通过。
- 未调用真实模型，未做最新 Chroma 检索 E2E，未做 Java/Python kill -9 崩溃恢复演练。
- 未做高并发、长时间运行或生产稳定性测试；OCR 分数和测试通过不代表中文表格识别率、医学正确率或自动医疗决策能力。
- `.github/workflows/backend.yml` 已配置 Java、Redis、MySQL、Python、Mongo 和运维测试，但尚未取得 GitHub Actions 在线运行结果。
- 管理端知识文件选择器仍只开放 MD/TXT，PDF/DOCX 页面接线待完成；报告异常项/来源的完整前端展示和审计页面也仍待实现。
- 入住评估需要机构真实表单，未虚构模板；未引入多租户、MQ、家属端、周期任务自动派发或自动医疗决策。
