# 楼栋房间与床位：领域模型

当前目录为架构骨架；下列为待实现文件，不代表已有代码。

| 计划文件 | 职责 |
|---|---|
| `Building.java` | 领域对象或查询投影；封装状态和业务不变量 |
| `Floor.java` | 领域对象或查询投影；封装状态和业务不变量 |
| `Room.java` | 领域对象或查询投影；封装状态和业务不变量 |
| `Bed.java` | 领域对象或查询投影；封装状态和业务不变量 |
| `FacilityRepository.java` | 应用所需的读写端口，独立于 MyBatis/Spring HTTP |

补充计划端口 `BedOccupancyQueryPort.java`：停用床位前检查占用；由协调层注册实现，避免模块服务互相注入。具体编排见 docs/architecture/08-implementation-boundaries.md。
