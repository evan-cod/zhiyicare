import { marked } from 'marked'
import DOMPurify from 'dompurify'

marked.setOptions({ breaks: true, gfm: true })

/**
 * 把模型返回的 Markdown 渲染为安全 HTML。
 * 模型输出属于不可信内容：必须经 DOMPurify 清洗，禁止脚本与内联事件。
 */
export function renderMarkdown(source: string): string {
  const raw = marked.parse(source ?? '', { async: false }) as string
  return DOMPurify.sanitize(raw, {
    ALLOWED_TAGS: ['p', 'br', 'strong', 'em', 'ul', 'ol', 'li', 'code', 'pre',
      'h1', 'h2', 'h3', 'h4', 'blockquote', 'hr', 'table', 'thead', 'tbody', 'tr', 'th', 'td'],
    ALLOWED_ATTR: []
  })
}
