import { afterEach, describe, expect, it, vi } from 'vitest'
import { createApp, defineComponent, h, nextTick, reactive, type App } from 'vue'
import AiComposer from '../../src/ui/pages/ai/components/AiComposer.vue'

const mounted: Array<{ app: App; root: HTMLElement }> = []

function mountComposer(overrides: { sending?: boolean; disabled?: boolean } = {}) {
  const state = reactive({
    value: '护理问题',
    sending: overrides.sending ?? false,
    disabled: overrides.disabled ?? false
  })
  const send = vi.fn()
  const stop = vi.fn()
  const Host = defineComponent({
    setup() {
      return () =>
        h(AiComposer, {
          modelValue: state.value,
          sending: state.sending,
          disabled: state.disabled,
          welcome: false,
          'onUpdate:modelValue': (value: string) => {
            state.value = value
          },
          onSend: send,
          onStop: stop
        })
    }
  })
  const root = document.createElement('div')
  document.body.append(root)
  const app = createApp(Host)
  app.mount(root)
  mounted.push({ app, root })
  return { state, root, send, stop }
}

function enterEvent(init: KeyboardEventInit = {}, keyCode?: number) {
  const event = new KeyboardEvent('keydown', { key: 'Enter', bubbles: true, cancelable: true, ...init })
  if (keyCode !== undefined) Object.defineProperty(event, 'keyCode', { value: keyCode })
  return event
}

afterEach(() => {
  while (mounted.length) {
    const { app, root } = mounted.pop()!
    app.unmount()
    root.remove()
  }
})

describe('AI 输入区键盘行为', () => {
  it('Enter 发送，Shift+Enter 保留换行默认行为', async () => {
    const { root, send } = mountComposer()
    const textarea = root.querySelector('textarea')!

    const enter = enterEvent()
    textarea.dispatchEvent(enter)
    const shiftEnter = enterEvent({ shiftKey: true })
    textarea.dispatchEvent(shiftEnter)
    await nextTick()

    expect(send).toHaveBeenCalledTimes(1)
    expect(enter.defaultPrevented).toBe(true)
    expect(shiftEnter.defaultPrevented).toBe(false)
  })

  it.each([{ isComposing: true }, { keyCode: 229 }])('IME 候选确认不发送：$isComposing$keyCode', async (options) => {
    const { root, send } = mountComposer()
    const textarea = root.querySelector('textarea')!
    const event = enterEvent({ isComposing: options.isComposing }, options.keyCode)
    textarea.dispatchEvent(event)
    await nextTick()

    expect(send).not.toHaveBeenCalled()
    expect(event.defaultPrevented).toBe(false)
  })

  it('生成中或历史加载中不能发送，但停止按钮仍发出停止事件', async () => {
    const { root, send, stop } = mountComposer({ sending: true, disabled: true })
    root.querySelector('textarea')!.dispatchEvent(enterEvent())
    root.querySelector<HTMLButtonElement>('.stop')!.click()
    await nextTick()

    expect(send).not.toHaveBeenCalled()
    expect(stop).toHaveBeenCalledTimes(1)
    expect(root.querySelector('.send')).toBeNull()
  })

  it('发送和停止切换保留按钮与输入焦点，点击行为随状态同步', async () => {
    const { state, root, stop } = mountComposer()
    const input = root.querySelector('textarea')!
    const action = root.querySelector<HTMLButtonElement>('.send-button')!
    action.focus()
    state.sending = true
    await nextTick()

    expect(root.querySelector('.send-button')).toBe(action)
    expect(root.querySelector('textarea')).toBe(input)
    expect(document.activeElement).toBe(action)
    expect(action.type).toBe('button')
    action.click()
    expect(stop).toHaveBeenCalledOnce()

    state.sending = false
    await nextTick()
    expect(root.querySelector('.send-button')).toBe(action)
    expect(action.type).toBe('submit')
    expect(document.activeElement).toBe(action)
  })

  it('输入通过 v-model 更新，空白问题禁用提交', async () => {
    const { state, root } = mountComposer()
    const textarea = root.querySelector('textarea')!
    textarea.value = '  '
    textarea.dispatchEvent(new Event('input', { bubbles: true }))
    await nextTick()

    expect(state.value).toBe('  ')
    expect(root.querySelector<HTMLButtonElement>('.send')!.disabled).toBe(true)
    root.querySelector('form')!.dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }))
    await nextTick()
    expect(root.querySelector<HTMLButtonElement>('.send')!.disabled).toBe(true)
  })
})
