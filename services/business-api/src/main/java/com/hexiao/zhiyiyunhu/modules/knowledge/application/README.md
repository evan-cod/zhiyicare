# 护理知识文档发布：应用用例

| 文件 | 职责 |
|---|---|
| `KnowledgeService.java` | 文档/版本、正文与 PDF/DOCX 上传、索引状态、自动/手动发布、读取权限和删除 |
| `KnowledgeFileAccessService.java` | 校验不可变版本、发布/管理权限、附件绑定和 SHA-256，签发内部 grant 并流式读取原件 |
| `KnowledgeFileBusinessAccessHandler.java` | 文件模块公开下载分发到知识版本授权，不通过裸 fileId 判断可读性 |

导入 READY 与发布状态分开；索引失败不自动发布。普通读者只能读取/下载当前已发布 READY 版本，管理者可预览历史版本。跨模块文件能力只经 `FileAccessApi`，不访问文件 Mapper。
