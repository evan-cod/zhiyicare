# 后台任务、回调与恢复

## 状态分开存储

AI 执行：QUEUED → RUNNING → SUCCEEDED / FAILED / NEEDS_INPUT；排队或运行可进入 CANCEL_REQUESTED，执行者确认后成为 CANCELLED。只有明确取消完成才显示 CANCELLED。

报告审核：NOT_READY → PENDING → CONFIRMED / REJECTED / SUPPLEMENT_REQUIRED。SUCCEEDED 且结果已同步验证后才进入 PENDING。护理主管的三种操作及结果不自动修改护理计划已于 2026-12-03 获用户确认。

- CONFIRMED：主管确认当前版本结果；是否调整护理计划由主管另行操作，不因确认自动触发计划变更。
- REJECTED：主管不接受当前结果，保留原因与历史，不自动重新分析。
- SUPPLEMENT_REQUIRED：主管要求补充资料，记录需要补充的内容。通过受授权的报告修订入口创建新 inputRevision，补充后明确提交新的 attempt；旧输入、结果及审核记录只读保留，新修订审核从 NOT_READY 开始，分析成功并同步后再次进入 PENDING。

SUPPLEMENT_REQUIRED 属于人工审核状态，与解析阶段的执行状态 NEEDS_INPUT 分开。人工审核不能修改 AI 执行终态；重复成功回调不得把已审核状态重置为 PENDING。补充说明必填、版本校验等为本次工程细化约定，具体上传者权限仍见权限文档。

传输状态（integration_submission/callback_deliveries）：PENDING、DELIVERING、DELIVERED、RETRY_WAIT、EXHAUSTED。传输失败不得冒充分析失败。

## 提交与可靠受理

1. Java 校验老人范围、输入版本和文件，事务写 ai_report 与 integration_submission。
2. 提交器调用 Python；请求含稳定 idempotencyKey、reportId、inputRevision、attempt。
3. Python 先持久化 ai_jobs，再返回 202 和 jobId；同键同请求返回已有 job，同键不同内容返回 409。
4. FastAPI BackgroundTasks 触发执行，不作为唯一恢复依据。补偿扫描器扫描持久化的 QUEUED、过期租约以及未送达回调。
5. Java 收到 jobId 后条件更新当前 attempt 的提交记录。即使响应丢失也按原幂等键重试，不生成第二个作业。
6. 回调可能先于提交响应到达：Java 先核对 reportId、inputRevision、attempt 和幂等键，条件绑定 jobId；后到的提交响应不能把终态降回运行态。

## 执行与恢复

- 执行者通过 Mongo 原子条件更新领取作业，递增 fencing token，周期续租。
- BackgroundTasks 和扫描器走同一领取逻辑，重复触发也只能一个执行者提交结果。
- 长同步 OCR/解析放到受控线程或子进程适配器，避免阻塞请求事件循环；设置资源和并发上限。
- 单服务也可能因重启/多 worker 重复扫描，因此禁止仅用进程内布尔锁做正确性保证。
- 第一版可从不可变输入重新分析，不承诺恢复模型生成到一半的内容；外部模型调用可能重复付费，需要记录 runNo 和费用相关计数。
- 取消是协作式：节点间检查，外部调用不能立即中止时等待其结束；取消后不得持久化为成功。
- 租约时长、心跳、扫描间隔和最大重试数在配置中显式提供，实施压测后确定。

## 结果与回调

先幂等写 report_results，再将 ai_jobs 更新为终态并登记回调。为适配单节点 Mongo，不依赖多文档事务；扫描器对“终态作业无回调记录”执行按 eventId 的幂等补建。

回调携带 eventId、reportId、jobId、inputRevision、attempt、status、resultVersion、resultDigest、occurredAt。Java 根据唯一 eventId 去重，并只接受当前作业的合法状态迁移；旧 attempt 不得覆盖新结果。

成功回调返回 2xx。暂时性错误退避重试；长期失败进入 EXHAUSTED 并可人工补偿。前端查询触发的对账和定时对账必须与回调共用同一应用方法。Python 的 GET result 返回固定版本结果，Java 验证摘要和字段后保存业务摘要；完整分析保持于 Mongo。

## 进度含义

progress 是阶段估计值，不宣称完成时间百分比。显示 stage 为主：待处理、提取、整理、分析、保存。回调重试显示“分析完成，业务同步中”，不能一直显示“分析中”。
