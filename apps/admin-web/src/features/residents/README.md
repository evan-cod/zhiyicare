# 老人档案

提供老人档案列表、详情、创建编辑、护理员分配与取消分配，以及入住历史查看。

- 列表支持姓名/档案号搜索、状态筛选和分页；新桌面页面位于 `src/ui/pages/residents/`。
- 详情集中展示关键护理信息、紧急联系人、健康备注、过敏信息和入住记录。
- 创建与编辑保留服务端乐观锁版本；身份证号只在重新填写时提交，详情仅显示脱敏值。
- `resident:write` 控制档案维护，`assignment:manage` 控制护理员分配及选项读取，服务端仍执行最终权限和数据范围校验。

请求与类型统一来自 `shared/api/residents.ts`，本目录不维护另一套接口实现。

## Composables

- `composables/useResidentList.ts`：列表取数、筛选分页、请求竞态、编辑入口与取消分配。
- `composables/useResidentDetail.ts`：详情与路由 ID 切换、独立入住历史重试、授权护理员选项和分配状态。
- `composables/useResidentForm.ts`：表单初始化、必填校验、创建/更新载荷、乐观锁版本与保存竞态。
- `composables/errors.ts`：统一提取现有 HTTP 错误信息。

上述 composable 不依赖任何展示组件；旧页面已删除，当前展示层复用同一业务内核。对应行为测试为 `tests/unit/residents.test.ts`。
