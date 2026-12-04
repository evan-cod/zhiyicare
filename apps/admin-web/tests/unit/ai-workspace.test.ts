import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, nextTick, type App } from 'vue'
import AiWorkspacePage from '@/ui/pages/ai/AiWorkspacePage.vue'
import { chatApi, type Conversation } from '@/features/ai-workbench/api/chat'

vi.mock('@/stores/auth', () => ({
  useAuthStore: () => ({ isSupervisor: true, me: { displayName: '测试主管' } })
}))
vi.mock('@/features/ai-workbench/api/chat', () => ({
  chatApi: { list: vi.fn(), assistant: vi.fn(), messages: vi.fn(), remove: vi.fn(), create: vi.fn() }
}))
let completeDrawerClose: (() => void) | undefined
vi.mock('@/ui/components/UiDrawer.vue', async () => {
  const { defineComponent, h } = await import('vue')
  return {
    default: defineComponent({
      props: { open: Boolean, title: { type: String, default: '' } },
      emits: ['after-close'],
      setup(props, { slots, emit }) {
        completeDrawerClose = () => emit('after-close')
        return () => (props.open ? h('aside', slots.default?.()) : null)
      }
    })
  }
})
const mounted: Array<{ app: App; root: HTMLElement }> = []
async function flush() {
  for (let i = 0; i < 6; i++) {
    await Promise.resolve()
    await nextTick()
  }
}
function button(root: HTMLElement, text: string) {
  return [...root.querySelectorAll('button')].find((item) => item.textContent?.includes(text))!
}
async function mount() {
  const root = document.createElement('div')
  document.body.append(root)
  const app = createApp(AiWorkspacePage)
  app.mount(root)
  mounted.push({ app, root })
  await flush()
  return root
}
beforeEach(() => {
  vi.clearAllMocks()
  vi.mocked(chatApi.assistant).mockResolvedValue({ name: '护理助手', description: '测试助手', model: 'test-model' })
  vi.mocked(chatApi.messages).mockResolvedValue([
    { messageId: 'old1', role: 'assistant', content: '历史回答正文', citations: [] }
  ])
})
afterEach(() => {
  while (mounted.length) {
    const { app, root } = mounted.pop()!
    app.unmount()
    root.remove()
  }
})

describe('护理助手入口与会话切换', () => {
  it('延迟加载的历史列表不覆盖新对话欢迎页，明确选择后才读取历史', async () => {
    let resolve!: (value: Conversation[]) => void
    vi.mocked(chatApi.list).mockReturnValue(
      new Promise((done) => {
        resolve = done
      })
    )
    const root = await mount()
    const composerInput = root.querySelector('textarea')
    resolve([{ id: 7, title: '过去的护理提问', messageCount: 2 }])
    await flush()
    expect(root.querySelector('.ai-welcome')).not.toBeNull()
    expect(chatApi.messages).not.toHaveBeenCalled()
    button(root, '对话记录').click()
    await flush()
    button(root, '过去的护理提问').click()
    await flush()
    expect(chatApi.messages).toHaveBeenCalledWith(7)
    expect(root.querySelector('textarea')).toBe(composerInput)
    expect(root.querySelector('.transcript')?.textContent).toContain('历史回答正文')
    button(root, '新对话').click()
    await flush()
    expect(root.querySelector('.ai-welcome')).not.toBeNull()
    expect(root.querySelector('textarea')).toBe(composerInput)
    expect(document.activeElement).toBe(root.querySelector('textarea'))
    expect(chatApi.create).not.toHaveBeenCalled()
  })
  it('从历史抽屉开始新对话，要等关闭完成才聚焦输入', async () => {
    vi.mocked(chatApi.list).mockResolvedValue([])
    const root = await mount()
    const input = root.querySelector('textarea')!
    const focus = vi.spyOn(input, 'focus')
    button(root, '对话记录').click()
    await flush()
    button(root, '开始新对话').click()
    await flush()
    expect(focus).not.toHaveBeenCalled()

    completeDrawerClose?.()
    await flush()
    expect(focus).toHaveBeenCalledOnce()
    expect(document.activeElement).toBe(input)
  })
  it('建议问题只填入输入框并移动焦点，不自动发送或创建会话', async () => {
    vi.mocked(chatApi.list).mockResolvedValue([])
    const root = await mount()
    button(root, '护理知识').click()
    await flush()
    const input = root.querySelector('textarea')!
    expect(input.value).toContain('口腔护理')
    expect(document.activeElement).toBe(input)
    expect(chatApi.create).not.toHaveBeenCalled()
  })
})
