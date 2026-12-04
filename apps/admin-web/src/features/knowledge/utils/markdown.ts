import { marked } from 'marked'
import DOMPurify from 'dompurify'

/** 文档正文按不可信输入处理，只允许排版与 HTTP(S) 参考链接。 */
export function renderKnowledgeMarkdown(source: string): string {
  const template = document.createElement('template')
  template.innerHTML = DOMPurify.sanitize(marked.parse(source, { async: false, gfm: true }) as string, {
    ALLOWED_TAGS: [
      'p',
      'br',
      'strong',
      'em',
      'ul',
      'ol',
      'li',
      'code',
      'pre',
      'h1',
      'h2',
      'h3',
      'h4',
      'blockquote',
      'hr',
      'table',
      'thead',
      'tbody',
      'tr',
      'th',
      'td',
      'a'
    ],
    ALLOWED_ATTR: ['href', 'title']
  })
  for (const link of template.content.querySelectorAll('a')) {
    if (!/^https?:\/\//i.test(link.getAttribute('href') ?? '')) {
      link.replaceWith(...link.childNodes)
    } else {
      link.target = '_blank'
      link.rel = 'noopener noreferrer'
    }
  }
  return template.innerHTML
}
