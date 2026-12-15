# 内部文件接口现状

本目录不再提供通用裸 `fileId` 内容下载。旧 `FileInternalController` 已移除，避免服务令牌绕过不可变版本与业务坐标校验。

实际取源端点位于：
- `modules/knowledge/controller/internal/KnowledgeInternalController.java`：知识版本 grant/content。
- `modules/aireport/controller/internal/ReportFileController.java`：报告 + 输入修订 + 文件 + attempt + 幂等键 grant/content。

新内部文件能力应优先复用上述版本化授权模式，不恢复通用文件卷读取旁路。
