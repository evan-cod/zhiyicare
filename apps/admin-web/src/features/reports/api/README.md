# 体检报告接口

`reports.ts` 对应现有 public 契约，包含报告与输入/审核类型以及 `reportsApi`：

- `list` / `get` / `create`：报告登记簿、详情和草稿创建。
- `upload`：通过共享 `http.upload` 提交 `REPORT_INPUT` multipart；净室页面用原生文件 input 调用同一函数。
- `saveInput` / `createRevision`：分别保存未锁定草稿和创建不可变的新输入版本。
- `submit`：提交当前 revision 的一次分析尝试。
- `review`：在查询参数中携带 `expectedRevision`、`expectedAttempt`、`expectedResultVersion`。

本次净室 UI 重建未修改本目录 API 的函数签名、请求路径、载荷或响应类型。
