# 共享基础类型

当前目录为架构骨架；下列为待实现文件，不代表已有代码。

| 计划文件 | 职责 |
|---|---|
| `BusinessException.java` | 稳定错误码 |
| `PageQuery.java` | 分页和排序白名单 |
| `PageResult.java` | 统一列表结构 |
| `EntityId.java` | 字符串化 ID 边界 |
| `UtcTime.java` | 统一时间转换 |

禁止 shared 引用具体业务模块。
