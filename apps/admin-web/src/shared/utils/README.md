# Markdown 正文渲染

`markdown.ts` 统一用 marked 解析正文，再用 DOMPurify 限制可用标签。解析选项只在当前调用生效。

- `renderCitedMarkdown` 保留回答中的单换行，移除原文链接，仅为正文中能匹配来源的编号生成引用按钮，跳过代码块。
- `renderKnowledgeMarkdown` 按标准 Markdown 段落排版，只允许 HTTP 和 HTTPS 参考链接，新窗口打开时设置 `noopener noreferrer`。
