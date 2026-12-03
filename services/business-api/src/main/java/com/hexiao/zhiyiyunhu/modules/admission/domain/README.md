# 入住转床与退住：领域模型

当前目录为架构骨架；下列为待实现文件，不代表已有代码。

| 计划文件 | 职责 |
|---|---|
| `AdmissionRecord.java` | 领域对象或查询投影；封装状态和业务不变量 |
| `ActiveResidency.java` | 领域对象或查询投影；封装状态和业务不变量 |
| `BedTransferRecord.java` | 领域对象或查询投影；封装状态和业务不变量 |
| `AdmissionRepository.java` | 应用所需的读写端口，独立于 MyBatis/Spring HTTP |
