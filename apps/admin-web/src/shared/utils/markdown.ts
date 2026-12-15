import { marked } from 'marked'
import DOMPurify from 'dompurify'

const formattingTags = [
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
  'td'
]

/** 两种正文都来自不可信输入。仅知识库允许参考链接，助手保留单换行。 */
function markdownTemplate(source: string, kind: 'answer' | 'document') {
  const documentMode = kind === 'document'
  const raw = marked.parse(source ?? '', { async: false, gfm: true, breaks: !documentMode })
  const template = document.createElement('template')
  template.innerHTML = DOMPurify.sanitize(raw, {
    ALLOWED_TAGS: documentMode ? [...formattingTags, 'a'] : formattingTags,
    ALLOWED_ATTR: documentMode ? ['href', 'title'] : []
  })
  return template
}

export function renderKnowledgeMarkdown(source: string): string {
  const template = markdownTemplate(source, 'document')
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

/** 在清洗后的文本节点中标记已核对引用，来源信息通过 DOM 属性赋值，避免 HTML 注入。 */
export function renderCitedMarkdown(
  source: string,
  citations: Array<{
    sourceIndex?: number
    documentTitle: string
    documentVersion: number
    section: string
    snippet: string
  }>
): string {
  const template = markdownTemplate(source, 'answer')
  const walker = document.createTreeWalker(template.content, NodeFilter.SHOW_TEXT)
  const nodes: Text[] = []
  while (walker.nextNode()) nodes.push(walker.currentNode as Text)
  for (const node of nodes) {
    if (node.parentElement?.closest('pre, code')) continue
    const text = node.textContent ?? ''
    const matches = [...text.matchAll(/\[(\d+)\]/g)]
    if (!matches.length) continue
    const fragment = document.createDocumentFragment()
    let offset = 0
    for (const match of matches) {
      fragment.append(text.slice(offset, match.index))
      const citation = citations.find((c) => c.sourceIndex === Number(match[1]))
      if (citation) {
        // 真实按钮让键盘用户可以用 Enter/Space 激活引用，由 AiTranscript 代理点击事件展开来源。
        const marker = document.createElement('sup')
        marker.className = 'source-marker'
        const button = document.createElement('button')
        button.type = 'button'
        button.dataset.sourceIndex = match[1]
        button.textContent = match[0]
        button.title = `${citation.documentTitle} · v${citation.documentVersion} · ${citation.section}\n${citation.snippet}`
        button.setAttribute('aria-label', `查看文档来源 ${match[1]}：${citation.documentTitle}`)
        marker.append(button)
        fragment.append(marker)
      } else fragment.append(match[0])
      offset = match.index! + match[0].length
    }
    fragment.append(text.slice(offset))
    node.replaceWith(fragment)
  }
  return template.innerHTML
}
