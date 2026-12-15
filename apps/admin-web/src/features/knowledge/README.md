# 知识库管理

护理文档目录、全文安全阅读、批量上传、在线编辑、索引进度、版本发布与删除。

- `composables/useKnowledgeLibrary.ts`：目录请求、标题/类别搜索、类别与状态筛选；列表请求序号防止手动刷新和后台轮询互相覆盖。
- `composables/useKnowledgeReader.ts`：详情、正文和版本选择；详情/正文独立代次在快速切换、关闭抽屉和卸载时失效，变更后的刷新只写回原打开代次。
- `composables/useKnowledgeWorkspace.ts`：组合目录和阅读状态，提供创建、逐文件上传、基于最新版本的编辑、索引重试、发布、下线、删除与索引轮询。变更后同时刷新目录和当前详情。
- `api/knowledge.ts`：现有同源知识库契约；正文独立加载，列表不携带全文，请求字段和状态枚举保持不变。
- `src/shared/utils/markdown.ts`：Markdown 经 marked + DOMPurify 白名单清洗，仅保留 HTTP(S) 参考链接，并附加 `noopener noreferrer`。

新展示页面位于 `src/ui/pages/knowledge/KnowledgeView.vue`，只使用原生控件与新 Ui 组件。阅读保留 `knowledge:read`，所有管理入口和 composable 变更操作保留 `knowledge:manage`；普通读者只能加载当前发布版，管理者可预览历史和未发布版本。

上传支持 PDF、DOCX 和 UTF-8 Markdown/TXT，逐文件保留失败原因。编辑请求继续提交 `sourceText`、`baseVersionId` 与 `autoPublish: true`；只有索引完成版本可发布，失败且未退役版本可重试，下线和删除保留确认。
