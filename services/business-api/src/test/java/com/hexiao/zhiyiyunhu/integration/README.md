# Java 测试：integration

当前目录为架构骨架；下列为待实现文件，不代表已有代码。

| 计划文件 | 职责 |
|---|---|
| `AdmissionConcurrencyTest.java` | 两个请求不能占同一床位 |
| `CareTaskBatchConcurrencyTest.java` | 锁过期/重试仍不重复 |
| `ReportCallbackIntegrationTest.java` | 早到、重复、乱序和旧 attempt 回调 |
