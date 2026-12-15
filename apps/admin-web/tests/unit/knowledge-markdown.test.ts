import { describe, expect, it } from 'vitest'
import { renderCitedMarkdown, renderKnowledgeMarkdown } from '../../src/shared/utils/markdown'

describe('知识正文安全阅读', () => {
  it('助手和知识库交替渲染时，各自保留换行和链接规则', () => {
    const source = '第一行\n第二行 [参考](https://example.org)'
    const before = renderKnowledgeMarkdown(source)
    const answer = renderCitedMarkdown(source, [])
    expect(answer).toContain('<br>')
    expect(answer).not.toContain('<a ')
    expect(before).toContain('<a ')
    expect(before).not.toContain('<br>')
    expect(renderKnowledgeMarkdown(source)).toBe(before)
  })

  it('渲染标题、完整段落和可打开的参考链接', () => {
    const html = renderKnowledgeMarkdown(
      '# 护理规范\n\n## 操作\n\n正文内容\n\nhttps://www.nhs.uk/conditions/pressure-sores/'
    )
    const root = document.createElement('div')
    root.innerHTML = html
    expect(root.querySelector('h2')?.textContent).toBe('操作')
    expect(root.textContent).toContain('正文内容')
    expect(root.querySelector('a')?.target).toBe('_blank')
    expect(root.querySelector('a')?.rel).toContain('noopener')
  })
  it('不执行文档中的脚本、事件或危险链接', () => {
    const root = document.createElement('div')
    root.innerHTML = renderKnowledgeMarkdown(
      '<script>alert(1)</script><img src=x onerror=alert(1)>\n\n<a href="javascript:alert(1)">危险</a> [文件](file:///etc/passwd) [相对路径](/admin)'
    )
    expect(root.querySelector('script,img,[onerror],a')).toBeNull()
    expect(root.textContent).toContain('危险')
  })
})
