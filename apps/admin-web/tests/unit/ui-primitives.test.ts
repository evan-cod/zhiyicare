import { createApp, nextTick, type App } from 'vue'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import UiStatus from '@/ui/components/UiStatus.vue'
import UiToastHost from '@/ui/components/UiToastHost.vue'
import { toast, useUiToasts } from '@/ui/composables/toast'

let app: App | undefined
let container: HTMLDivElement | undefined

function mount(component: object, props?: Record<string, unknown>) {
  container = document.createElement('div')
  document.body.append(container)
  app = createApp(component, props)
  app.mount(container)
}

beforeEach(() => {
  vi.useFakeTimers()
})

afterEach(() => {
  app?.unmount()
  container?.remove()
  const { messages, dismiss } = useUiToasts()
  messages.value.forEach((item) => dismiss(item.id))
  vi.useRealTimers()
  app = undefined
  container = undefined
})

describe('共享 UI 基元', () => {
  it('状态标签保留文字语义和指定色调', () => {
    mount(UiStatus, { label: '执行中', tone: 'warning' })
    const status = container?.querySelector('.ui-status')
    expect(status?.textContent).toBe('执行中')
    expect(status?.classList.contains('is-warning')).toBe(true)
  })

  it('成功提示自动消失，关闭后立即退出消息状态并在离场结束移除 DOM', async () => {
    mount(UiToastHost)
    toast.success('已保存')
    toast.error('保存失败')
    await nextTick()
    expect(container?.textContent).toContain('已保存')
    expect(container?.textContent).toContain('保存失败')
    expect(container?.querySelector('[role="alert"]')?.textContent).toContain('保存失败')

    await vi.advanceTimersByTimeAsync(4500)
    await nextTick()
    expect(container?.textContent).not.toContain('已保存')
    expect(container?.textContent).toContain('保存失败')

    const close = container?.querySelector<HTMLButtonElement>('.toast.is-error button')
    close?.click()
    await nextTick()
    expect(useUiToasts().messages.value).toHaveLength(0)
    expect(container?.querySelector('.toast.is-error')?.hasAttribute('inert')).toBe(true)
    await vi.advanceTimersByTimeAsync(100)
    expect(container?.textContent).not.toContain('保存失败')
  })
})
