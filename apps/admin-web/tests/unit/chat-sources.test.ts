import { afterEach, describe, expect, it, vi } from 'vitest'
import { createApp, defineComponent, h, nextTick, reactive, type App } from 'vue'
import { renderCitedMarkdown } from '../../src/shared/utils/markdown'
import ChatStream from '../../src/ui/pages/ai/components/AiTranscript.vue'
import type { ChatMessage } from '../../src/features/ai-workbench/composables/useAiChat'

// jsdom 未启用可视化时补齐 rAF，组件的自动滚动依赖它。
if (typeof globalThis.requestAnimationFrame !== 'function') {
  globalThis.requestAnimationFrame = ((callback: FrameRequestCallback) =>
    setTimeout(() => callback(0), 0)) as unknown as typeof requestAnimationFrame
  globalThis.cancelAnimationFrame = ((handle: number) =>
    clearTimeout(handle as unknown as ReturnType<typeof setTimeout>)) as typeof cancelAnimationFrame
}

describe('回答中的文档引用', () => {
  it('保留正文来源编号，标记为可键盘激活的按钮，不标记未知来源', () => {
    const html = renderCitedMarkdown('护理安排 [2]，其他说明 [1]。', [
      {
        sourceIndex: 2,
        documentTitle: '合成文档',
        documentVersion: 3,
        section: '沟通',
        snippet: '介绍日常作息。'
      }
    ])
    const root = document.createElement('div')
    root.innerHTML = html
    const markers = root.querySelectorAll('sup.source-marker')
    expect(markers).toHaveLength(1)
    const button = markers[0].querySelector('button')!
    expect(button.textContent).toBe('[2]')
    expect(button.type).toBe('button')
    expect(button.dataset.sourceIndex).toBe('2')
    expect(button.title).toContain('合成文档 · v3 · 沟通')
    expect(button.title).toContain('介绍日常作息。')
    expect(button.getAttribute('aria-label')).toBe('查看文档来源 2：合成文档')
    expect(root.textContent).toContain('[1]')
    expect(root.querySelectorAll('button')).toHaveLength(1)
  })

  it('不允许模型内容或文档元数据注入 HTML', () => {
    const html = renderCitedMarkdown('<img src=x onerror=alert(1)> 内容 [1]', [
      {
        sourceIndex: 1,
        documentTitle: '"><img src=x onerror=alert(2)>',
        documentVersion: 1,
        section: '测试',
        snippet: '<script>alert(3)</script>'
      }
    ])
    const root = document.createElement('div')
    root.innerHTML = html
    expect(root.querySelector('img,script,[onerror]')).toBeNull()
    expect(root.querySelector('.source-marker button')?.title).toContain('<script>')
  })

  it('旧消息不推断来源编号，不修改代码里的数字', () => {
    const source = { documentTitle: '旧文档', documentVersion: 1, section: '旧记录', snippet: '原文' }
    expect(renderCitedMarkdown('旧引用 [2]', [source])).not.toContain('<sup')
    expect(renderCitedMarkdown('`[1]`', [{ ...source, sourceIndex: 1 }])).not.toContain('<sup')
  })
})

const mounted: Array<{ app: App; root: HTMLElement }> = []

function mountStream(initial: ChatMessage[]) {
  const state = reactive({ messages: initial, stageLabel: '', loading: false })
  const host = defineComponent({
    setup() {
      return () => h(ChatStream, { messages: state.messages, stageLabel: state.stageLabel, loading: state.loading })
    }
  })
  const root = document.createElement('div')
  document.body.append(root)
  const app = createApp(host)
  app.mount(root)
  mounted.push({ app, root })
  return { state, root }
}

afterEach(() => {
  while (mounted.length) {
    const { app, root } = mounted.pop()!
    app.unmount()
    root.remove()
  }
})

describe('回答流的无障碍播报', () => {
  it('首次发送使消息区挂载时，也播报正在生成', async () => {
    const { root } = mountStream([
      { messageId: 'new-live', role: 'assistant', content: '', citations: [], streaming: true }
    ])
    await nextTick()
    expect(root.querySelector('.sr-only')?.textContent).toBe('护理助手开始生成回答。')
  })

  it('加载历史会话时不播报', async () => {
    const { root } = mountStream([{ messageId: 'h1', role: 'assistant', content: '既往回答', citations: [] }])
    await nextTick()
    expect(root.querySelector('.sr-only')?.textContent).toBe('')
  })

  it('开始、完成与失败各播报一次，流式增量不触发播报', async () => {
    const { state, root } = mountStream([])
    const live = () => root.querySelector('.sr-only')?.textContent
    state.messages.push(
      { messageId: 'u1', role: 'user', content: '问题', citations: [] },
      { messageId: 'a1', role: 'assistant', content: '', citations: [], streaming: true }
    )
    await nextTick()
    expect(live()).toBe('护理助手开始生成回答。')

    const assistantNode = root.querySelector('.message.assistant')
    const assistant = state.messages[1]
    assistant.content = '翻身'
    await nextTick()
    assistant.content = '翻身时应每两小时一次'
    await nextTick()
    expect(root.querySelector('.message.assistant')).toBe(assistantNode)
    expect(live()).toBe('护理助手开始生成回答。')

    assistant.streaming = false
    await nextTick()
    expect(live()).toBe('护理助手回答完成：翻身时应每两小时一次')

    state.messages.push(
      { messageId: 'u2', role: 'user', content: '第二个问题', citations: [] },
      { messageId: 'a2', role: 'assistant', content: '', citations: [], streaming: true }
    )
    await nextTick()
    expect(live()).toBe('护理助手开始生成回答。')
    const failed = state.messages[3]
    failed.status = '回答生成失败，请重试'
    failed.streaming = false
    await nextTick()
    expect(live()).toBe('护理助手回答未完成：回答生成失败，请重试')
  })

  it('用户停止生成时播报停止状态', async () => {
    const { state, root } = mountStream([])
    state.messages.push({
      messageId: 'a1',
      role: 'assistant',
      content: '部分内容',
      citations: [],
      streaming: true
    })
    await nextTick()
    const assistant = state.messages[0]
    assistant.status = '已停止生成'
    assistant.streaming = false
    await nextTick()
    expect(root.querySelector('.sr-only')?.textContent).toBe('护理助手已停止生成。')
  })
})

describe('引用来源的展开操作', () => {
  it('激活引用按钮会展开对应来源并聚焦摘要', async () => {
    const citation = {
      documentId: 1,
      documentTitle: '合成文档',
      documentVersion: 3,
      section: '沟通',
      chunkId: 'c1',
      snippet: '介绍日常作息。',
      sourceIndex: 2
    }
    const { root } = mountStream([
      { messageId: 'm1', role: 'assistant', content: '护理安排 [2]。', citations: [citation] }
    ])
    await nextTick()
    const details = root.querySelector<HTMLDetailsElement>('#chat-citation-m1-2')!
    expect(details.open).toBe(false)
    const summary = details.querySelector('summary')!
    const focusSpy = vi.spyOn(summary, 'focus').mockImplementation(() => {})
    // 真实 button 的 Enter/Space 在浏览器中同样派发 click 事件。
    const marker = root.querySelector<HTMLButtonElement>('.source-marker button[data-source-index="2"]')!
    marker.click()
    expect(details.open).toBe(true)
    expect(focusSpy).toHaveBeenCalledWith({ preventScroll: true })
  })

  it('点击非引用内容不会展开来源', async () => {
    const citation = {
      documentId: 1,
      documentTitle: '合成文档',
      documentVersion: 3,
      section: '沟通',
      chunkId: 'c1',
      snippet: '介绍日常作息。',
      sourceIndex: 2
    }
    const { root } = mountStream([
      { messageId: 'm1', role: 'assistant', content: '护理安排 [2]。', citations: [citation] }
    ])
    await nextTick()
    root.querySelector<HTMLElement>('.markdown p')!.click()
    expect(root.querySelector<HTMLDetailsElement>('#chat-citation-m1-2')!.open).toBe(false)
  })
})
