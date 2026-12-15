# Python 测试：integration

`test_mongo_recovery.py` 在显式设置 `ZYAI_TEST_MONGO_URI` 后运行，每个测试使用随机独立合成数据库并在结束后删除：

- 聊天：同会话原子领取、clientRequestId 去重、消息幂等投影、过期请求 INTERRUPTED、旧 worker 不得补写消息。
- 报告：两个 worker 只有一个能 claim、租约到期接管、旧 fencing 不得写结果、终态结果与回调投递可恢复。
- 旧结果：已有 report_results 行只补缺失的 revision/status/resultDigest，不替换原结果正文。

未配置 URI 时测试跳过，不计作真实数据库通过证据。运行示例：`ZYAI_TEST_MONGO_URI=mongodb://127.0.0.1:27017/ python -m pytest tests/integration/test_mongo_recovery.py`。仅使用临时或专用测试实例，禁止指向生产库。

Chroma 真实检索和进程 kill/restart 尚未在本目录形成自动化集成测试。
