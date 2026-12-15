# 操作审计：应用用例

`AuditService.java` 同时提供追加写入和范围查询：服务端确定 actor/trace 与时间，成功业务埋点加入现有事务；查询按 ADMIN/SUPERVISOR/CAREGIVER 计算允许范围，执行稳定分页并输出脱敏 detail。护理员老人范围通过 `ResidentAccessApi` 获取，不访问分配 Mapper。未登记对象和历史自由文本 detail 默认不返回。
