# 操作审计：模块接口

`AuditApi.java` 是其他业务模块追加审计的唯一入口，使用受控 action/objectType 和封闭 Metadata，避免调用方写入任意老人正文、备注、密码或令牌。SUCCESS 埋点必须加入现有业务事务； actor、trace 和时间由审计服务补齐。
