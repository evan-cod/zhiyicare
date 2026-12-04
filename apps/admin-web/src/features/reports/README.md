# 体检报告

PDF、图片、手工文字和指标混合输入，支持执行进度、不可变输入版本、结果查看和主管审核。请求只通过本模块既有 `api/reports.ts` 与共享 HTTP 客户端，服务端执行权限和数据范围校验。

## 实现分层

- `api/reports.ts`：既有列表、详情、创建、上传、草稿、revision、提交和审核接口；净室重建未改变函数签名、路径或参数。
- `composables/`：净室页面共用的列表请求、候选加载、草稿输入、原生文件上传、详情轮询、提交与审核版本保护。
- `pages/`、`components/`：旧展示代码已全部删除，不再包含运行时代码。
- `src/ui/pages/reports/`：使用原生控件和净室 Ui 组件的新列表、详情、输入、结果与审核展示。

## 业务不变量

执行状态 `executionStatus` 与审核状态 `reviewStatus` 分别展示，不能合并为一个“报告状态”。提交后的输入不可修改；`FAILED` 可直接重试服务端已保存的 revision，而 `NEEDS_INPUT` 或主管 `NEEDS_MORE_INPUT` 必须通过 `createRevision` 准备新版，不能回写旧版。

审核请求始终携带打开审核弹窗时绑定的 `expectedRevision`、`expectedAttempt`、`expectedResultVersion`。409 后刷新详情并让操作者基于最新版本重新审核。分析中每 4 秒轮询，终态、请求失效和组件卸载都会停止后续轮询。

AI 摘要仅展示服务端返回值，不生成虚构指标或推测百分比；任何审核结论都不自动修改护理计划。
