# 老人档案与护理员分配：模块接口

ResidentAccessApi 是跨模块数据范围与批量展示名查询的唯一接口；查询 Mapper 保留在 resident 模块内部。

| 计划文件 | 职责 |
|---|---|
| `ResidentApi.java` | 向其他模块暴露最小操作或查询接口 |
| `ResidentView.java` | 跨模块只读结构，不泄露持久化实体 |
