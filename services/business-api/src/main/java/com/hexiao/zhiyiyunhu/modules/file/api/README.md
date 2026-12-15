# 私有文件与授权下载：模块接口

| 文件 | 职责 |
|---|---|
| `FileAccessApi.java` | 向其他模块提供最小文件元数据、业务绑定和私有流读取能力，不暴露存储键 |
| `FileGrantApi.java` | 签发/验证短期文件授权；claims 包含业务、版本、文件、摘要，可含执行坐标 |
| `FileBusinessAccessHandler.java` | 报告、知识等业务模块提供各自的公开下载权限检查 |

跨模块只使用这些 application API，不访问文件 Mapper，也不自行拼接存储路径。
