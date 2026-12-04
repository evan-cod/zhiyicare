/* global WheelEvent */
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, defineComponent, h, nextTick, reactive, ref, type App } from 'vue'
import AiTranscript from '@/ui/pages/ai/components/AiTranscript.vue'
import type { ChatMessage } from '@/features/ai-workbench/composables/useAiChat'

const mounted: Array<{ app: App; root: HTMLElement }> = []
let resized: (() => void) | undefined
let reduce = false
beforeEach(() => {
  vi.useFakeTimers()
  reduce = false
  vi.stubGlobal('matchMedia', () => ({ matches: reduce, addEventListener: vi.fn(), removeEventListener: vi.fn() }))
  vi.stubGlobal(
    'ResizeObserver',
    class {
      constructor(callback: () => void) {
        resized = callback
      }
      observe() {}
      disconnect() {}
    }
  )
  vi.stubGlobal('requestAnimationFrame', (callback: FrameRequestCallback) =>
    setTimeout(() => callback(performance.now()), 16)
  )
  vi.stubGlobal('cancelAnimationFrame', (timer: ReturnType<typeof setTimeout>) => clearTimeout(timer))
})
afterEach(() => {
  while (mounted.length) {
    const { app, root } = mounted.pop()!
    app.unmount()
    root.remove()
  }
  vi.useRealTimers()
  vi.unstubAllGlobals()
})
function mount(initial: ChatMessage[] = []) {
  const state = reactive({ messages: initial })
  const instance = ref<InstanceType<typeof AiTranscript>>()
  const app = createApp(
    defineComponent({ setup: () => () => h(AiTranscript, { ref: instance, messages: state.messages }) })
  )
  const root = document.createElement('div')
  document.body.append(root)
  app.mount(root)
  mounted.push({ app, root })
  const viewport = root.querySelector<HTMLElement>('.transcript')!
  let height = 1400
  let visibleHeight = 400
  Object.defineProperty(viewport, 'clientHeight', { configurable: true, get: () => visibleHeight })
  Object.defineProperty(viewport, 'scrollHeight', { configurable: true, get: () => height })
  return {
    state,
    root,
    viewport,
    instance,
    resize: (value: number, visible = visibleHeight) => {
      height = value
      visibleHeight = visible
      resized?.()
    }
  }
}
async function advance(ms: number) {
  await vi.advanceTimersByTimeAsync(ms)
  await nextTick()
}
function stream(id = 'live'): ChatMessage {
  return { messageId: id, role: 'assistant', content: '', citations: [], streaming: true }
}

describe('护理回答的渐进呈现', () => {
  it('同一批次收到整段正文与 done，也不会将全文闪现；不改动实际消息', async () => {
    const { state, root } = mount()
    state.messages.push(stream())
    const full = '这是需要平滑出现的护理回答。'.repeat(35)
    state.messages[0].content = full
    state.messages[0].streaming = false
    await nextTick()
    const markdown = () => root.querySelector('.markdown')!.textContent!.trim()
    expect(markdown()).toBe('')
    await advance(96)
    expect(markdown().length).toBeGreaterThan(0)
    expect(markdown().length).toBeLessThan(full.length)
    expect(state.messages[0].content).toBe(full)
    await advance(6000)
    expect(markdown()).toBe(full)
    expect(root.querySelector('.thinking')).toBeNull()
  })
  it('历史正文与减少动态效果偏好立即显示', async () => {
    const historical = mount([{ ...stream('old'), streaming: false, content: '历史完整回答' }])
    await nextTick()
    expect(historical.root.querySelector('.markdown')?.textContent).toContain('历史完整回答')
    reduce = true
    const reduced = mount()
    reduced.state.messages.push(stream())
    reduced.state.messages[0].content = '立即显示完整回答'
    await nextTick()
    expect(reduced.root.querySelector('.markdown')?.textContent).toContain('立即显示完整回答')
  })
  it('停止时立即呈现已经收到的部分，切换会话不会继续输出旧内容', async () => {
    const { state, root } = mount()
    state.messages.push(stream())
    state.messages[0].content = '已经收到但尚未全部显示'.repeat(30)
    await advance(64)
    state.messages[0].status = '已停止生成'
    state.messages[0].streaming = false
    await nextTick()
    expect(root.querySelector('.markdown')?.textContent?.trim()).toBe(state.messages[0].content)
    state.messages = [{ ...stream('history'), streaming: false, content: '另一段历史' }]
    await advance(5000)
    expect(root.querySelectorAll('.message')).toHaveLength(1)
    expect(root.querySelector('.markdown')?.textContent?.trim()).toBe('另一段历史')
  })
  it('来源引用只在对应来源可展开时变为按钮', async () => {
    const { state, root } = mount()
    state.messages.push(stream())
    state.messages[0].content = '回答 [1]。'.repeat(20)
    state.messages[0].citations = [
      { documentTitle: '来源', documentVersion: 1, section: '示例', snippet: '片段', sourceIndex: 1 }
    ]
    await advance(250)
    expect(root.querySelector('.source-marker button')).toBeNull()
    state.messages[0].streaming = false
    await advance(4000)
    expect(root.querySelector('.source-marker button')).not.toBeNull()
    expect(root.querySelector('details')).not.toBeNull()
  })
  it('卸载后清理呈现计时器与滚动帧', async () => {
    const { state, app } = { ...mount(), app: mounted.at(-1)!.app }
    state.messages.push(stream())
    state.messages[0].content = '等待逐段展示'.repeat(100)
    await nextTick()
    app.unmount()
    expect(vi.getTimerCount()).toBe(0)
    mounted.pop()?.root.remove()
  })
})

describe('阅读位置与跟随', () => {
  it('向上滚动后，新正文和尺寸变化均不抢回底部；明确返回最新才恢复跟随', async () => {
    const { viewport, state, root, resize } = mount([stream()])
    await advance(32)
    expect(viewport.scrollTop).toBe(1000)
    viewport.dispatchEvent(new WheelEvent('wheel', { deltaY: -80 }))
    viewport.scrollTop = 920
    viewport.dispatchEvent(new Event('scroll'))
    state.messages[0].content = '生成中的新正文'.repeat(40)
    resize(1700)
    await advance(500)
    expect(viewport.scrollTop).toBe(920)
    expect(root.querySelector('.jump-to-latest')).not.toBeNull()
    root.querySelector<HTMLButtonElement>('.jump-to-latest')!.click()
    await advance(800)
    expect(viewport.scrollTop).toBe(1300)
    expect(document.activeElement).toBe(viewport)
    resize(1800)
    await advance(32)
    expect(viewport.scrollTop).toBeGreaterThan(1300)
    expect(viewport.scrollTop).toBeLessThan(1400)
    await advance(300)
    expect(viewport.scrollTop).toBe(1400)
  })
  it('视口变大造成浏览器向上钳制时仍跟随，行增长以连续帧缓动并能立即打断', async () => {
    const { viewport, root, resize } = mount([stream()])
    await advance(32)
    expect(viewport.scrollTop).toBe(1000)
    resize(1400, 650)
    viewport.scrollTop = 750
    viewport.dispatchEvent(new Event('scroll'))
    // A composer transition grows the viewport before the next content reflow.
    resize(1500, 650)
    await advance(32)
    expect(viewport.scrollTop).toBeGreaterThan(750)
    expect(viewport.scrollTop).toBeLessThan(850)
    expect(root.querySelector('.jump-to-latest')).toBeNull()
    const readingTop = viewport.scrollTop
    viewport.dispatchEvent(new WheelEvent('wheel', { deltaY: -5 }))
    resize(1600, 650)
    await advance(400)
    expect(viewport.scrollTop).toBe(readingTop)
    expect(root.querySelector('.jump-to-latest')).not.toBeNull()
  })
  it('不足 140px 的微小上滚也暂停，内容变短到近底部不能擅自恢复', async () => {
    const { viewport, resize } = mount([stream()])
    await advance(32)
    viewport.dispatchEvent(new WheelEvent('wheel', { deltaY: -5 }))
    viewport.scrollTop = 995
    viewport.dispatchEvent(new Event('scroll'))
    resize(1405)
    await advance(48)
    expect(viewport.scrollTop).toBe(995)
    resize(1500)
    await advance(48)
    expect(viewport.scrollTop).toBe(995)
    viewport.dispatchEvent(new WheelEvent('wheel', { deltaY: 200 }))
    viewport.scrollTop = 1090
    viewport.dispatchEvent(new Event('scroll'))
    await advance(160)
    expect(viewport.scrollTop).toBe(1100)
  })
  it('键盘与滚动条上移同样暂停；显式发送定位重新跟随', async () => {
    const { viewport, instance, resize } = mount([stream()])
    await advance(32)
    viewport.dispatchEvent(new KeyboardEvent('keydown', { key: 'PageUp', bubbles: true }))
    resize(1500)
    await advance(32)
    expect(viewport.scrollTop).toBe(1000)
    instance.value?.scrollToBottom()
    await advance(32)
    expect(viewport.scrollTop).toBe(1100)
    viewport.dispatchEvent(new Event('pointerdown'))
    viewport.scrollTop = 700
    viewport.dispatchEvent(new Event('scroll'))
    resize(1700)
    await advance(32)
    expect(viewport.scrollTop).toBe(700)
  })
  it('触摸向上查看历史会暂停，并且清空后的新会话不会继承旧阅读位置', async () => {
    const { viewport, state, resize } = mount([stream()])
    await advance(32)
    const touch = (name: string, y: number) => {
      const event = new Event(name)
      Object.defineProperty(event, 'touches', { value: [{ clientY: y }] })
      viewport.dispatchEvent(event)
    }
    touch('touchstart', 100)
    touch('touchmove', 160)
    resize(1600)
    await advance(32)
    expect(viewport.scrollTop).toBe(1000)
    state.messages = []
    await nextTick()
    state.messages.push(stream('next'))
    await advance(32)
    expect(viewport.scrollTop).toBe(1200)
  })
  it('按住滚动条或选择文字时立即取消待执行的跟随帧', async () => {
    const { viewport, instance, resize } = mount([stream()])
    await advance(32)
    viewport.scrollTop = 500
    viewport.dispatchEvent(new Event('scroll'))
    instance.value?.scrollToBottom(true)
    viewport.dispatchEvent(new Event('pointerdown'))
    resize(1600)
    await advance(100)
    expect(viewport.scrollTop).toBe(500)
  })
  it('打开来源时暂停跟随，展开内容不会被滚出视口', async () => {
    const { root, viewport, resize } = mount([
      {
        ...stream('source'),
        streaming: false,
        content: '回答 [1]',
        citations: [
          { documentTitle: '合成来源', documentVersion: 1, section: '示例', snippet: '合成片段', sourceIndex: 1 }
        ]
      }
    ])
    await advance(32)
    root.querySelector<HTMLElement>('summary')!.click()
    resize(1750)
    await advance(32)
    expect(viewport.scrollTop).toBe(1000)
  })
})
