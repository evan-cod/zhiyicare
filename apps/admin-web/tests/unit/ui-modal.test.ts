import { createApp, h, nextTick, reactive, type App, type Component } from 'vue'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import UiModal from '@/ui/components/UiModal.vue'
import UiDrawer from '@/ui/components/UiDrawer.vue'

interface DialogProps {
  title: string
  modelValue?: boolean
  open?: boolean
  busy?: boolean
}
interface MountedDialog {
  app: App
  host: HTMLDivElement
  props: DialogProps
  dialog: HTMLDialogElement
  updated: ReturnType<typeof vi.fn>
  closed: ReturnType<typeof vi.fn>
  afterClosed: ReturnType<typeof vi.fn>
  details: { text: string }
  action: ReturnType<typeof vi.fn>
  unmount: () => void
}

const mounts: MountedDialog[] = []
let originalShowModal: PropertyDescriptor | undefined
let originalClose: PropertyDescriptor | undefined
let showModal: ReturnType<typeof vi.fn>
let closeDialog: ReturnType<typeof vi.fn>

async function flush() {
  for (let i = 0; i < 4; i++) await nextTick()
}

function button(label: string) {
  const element = document.createElement('button')
  element.textContent = label
  document.body.append(element)
  return element
}

function mountDialog(component: Component, initial: Partial<DialogProps> = {}) {
  const props = reactive<DialogProps>({ title: '护理资料', ...initial })
  const updated = vi.fn((value: boolean) => {
    if (props.modelValue !== undefined) props.modelValue = value
  })
  const closed = vi.fn(() => {
    if (props.modelValue === undefined) props.open = false
  })
  const afterClosed = vi.fn()
  const details = reactive({ text: '护理资料正文' })
  const action = vi.fn()
  const host = document.createElement('div')
  document.body.append(host)
  const app = createApp({
    render: () =>
      h(
        component,
        { ...props, 'onUpdate:modelValue': updated, onClose: closed, onAfterClose: afterClosed },
        {
          default: () => [
            h('p', { class: 'detail-text' }, details.text),
            h('input', { 'aria-label': '备注' }),
            h('button', { class: 'last-control', onClick: action }, '保存')
          ]
        }
      )
  })
  app.mount(host)
  const dialog = host.querySelector('dialog') as HTMLDialogElement
  let active = true
  const unmount = () => {
    if (!active) return
    app.unmount()
    active = false
    host.remove()
  }
  const mounted = { app, host, props, dialog, updated, closed, afterClosed, details, action, unmount }
  mounts.push(mounted)
  return mounted
}

beforeEach(() => {
  // Vue compares event and listener timestamps. Keep synthetic clicks ordered even
  // when mounting and dispatch happen within the same real millisecond in jsdom.
  let eventTime = Date.now()
  vi.spyOn(Date, 'now').mockImplementation(() => ++eventTime)
  // jsdom 没有原生 dialog API。只补浏览器语义：open 状态、初始焦点、
  // 真正关闭时归还焦点与 close 事件；关闭已关闭的 dialog 必须是空操作。
  originalShowModal = Object.getOwnPropertyDescriptor(HTMLDialogElement.prototype, 'showModal')
  originalClose = Object.getOwnPropertyDescriptor(HTMLDialogElement.prototype, 'close')
  const focusedBeforeOpen = new WeakMap<HTMLDialogElement, HTMLElement | null>()
  showModal = vi.fn(function (this: HTMLDialogElement) {
    if (this.open) return
    focusedBeforeOpen.set(this, document.activeElement as HTMLElement | null)
    this.setAttribute('open', '')
    this.querySelector<HTMLElement>('button:not(:disabled),input:not(:disabled),[tabindex="0"]')?.focus()
  })
  closeDialog = vi.fn(function (this: HTMLDialogElement) {
    if (!this.open) return
    this.removeAttribute('open')
    const target = focusedBeforeOpen.get(this)
    if (target?.isConnected) target.focus()
    focusedBeforeOpen.delete(this)
    this.dispatchEvent(new Event('close'))
  })
  Object.defineProperty(HTMLDialogElement.prototype, 'showModal', { configurable: true, value: showModal })
  Object.defineProperty(HTMLDialogElement.prototype, 'close', { configurable: true, value: closeDialog })
})

afterEach(() => {
  mounts.splice(0).forEach((view) => view.unmount())
  document.body.innerHTML = ''
  vi.useRealTimers()
  vi.restoreAllMocks()
  vi.unstubAllGlobals()
  if (originalShowModal) Object.defineProperty(HTMLDialogElement.prototype, 'showModal', originalShowModal)
  else Reflect.deleteProperty(HTMLDialogElement.prototype, 'showModal')
  if (originalClose) Object.defineProperty(HTMLDialogElement.prototype, 'close', originalClose)
  else Reflect.deleteProperty(HTMLDialogElement.prototype, 'close')
})

for (const [name, component] of [
  ['UiModal', UiModal],
  ['UiDrawer', UiDrawer]
] as const) {
  describe(`${name} 真实弹层交互`, () => {
    it('未传 v-model 时 open=true 能打开，省略的 Boolean 不会被当成 false 覆盖', async () => {
      const opener = button('打开资料')
      opener.focus()
      const view = mountDialog(component, { open: true })
      await flush()
      expect(view.dialog.open).toBe(true)
      expect(view.dialog.getAttribute('aria-label')).toBe('护理资料')
      expect(view.dialog.getAttribute('aria-modal')).toBe('true')
      expect(showModal).toHaveBeenCalledTimes(1)
      expect(view.dialog.contains(document.activeElement)).toBe(true)
    })

    it('显式 v-model Boolean 优先于 open，包括 false，更新为 true 后可打开', async () => {
      const view = mountDialog(component, { modelValue: false, open: true })
      await flush()
      expect(view.dialog.open).toBe(false)
      view.props.modelValue = true
      await flush()
      expect(view.dialog.open).toBe(true)
      view.props.modelValue = false
      await flush()
      expect(view.dialog.open).toBe(false)
    })

    it('关闭按钮同时发出 update:modelValue 和 close，并归还打开前的焦点', async () => {
      const opener = button('打开表单')
      opener.focus()
      const view = mountDialog(component, { modelValue: true })
      await flush()
      view.dialog.querySelector<HTMLButtonElement>('[aria-label="关闭"]')?.click()
      await flush()
      expect(view.updated).toHaveBeenCalledExactlyOnceWith(false)
      expect(view.closed).toHaveBeenCalledTimes(1)
      expect(view.props.modelValue).toBe(false)
      expect(view.dialog.open).toBe(false)
      expect(document.activeElement).toBe(opener)
    })

    it('Esc 的原生 cancel 事件被阻止后走统一关闭事件，open 受控用法也能关闭', async () => {
      const opener = button('打开抽屉')
      opener.focus()
      const view = mountDialog(component, { open: true })
      await flush()
      const cancel = new Event('cancel', { cancelable: true })
      expect(view.dialog.dispatchEvent(cancel)).toBe(false)
      await flush()
      expect(cancel.defaultPrevented).toBe(true)
      expect(view.updated).toHaveBeenCalledExactlyOnceWith(false)
      expect(view.closed).toHaveBeenCalledTimes(1)
      expect(view.dialog.open).toBe(false)
      expect(document.activeElement).toBe(opener)
    })

    it('busy 时关闭按钮、Esc 和遮罩都不能关闭，解除 busy 后允许关闭', async () => {
      const view = mountDialog(component, { open: true, busy: true })
      await flush()
      const closeButton = view.dialog.querySelector<HTMLButtonElement>('[aria-label="关闭"]')!
      expect(closeButton.disabled).toBe(true)
      closeButton.click()
      const cancel = new Event('cancel', { cancelable: true })
      view.dialog.dispatchEvent(cancel)
      view.dialog.dispatchEvent(new MouseEvent('click', { bubbles: true }))
      await flush()
      expect(cancel.defaultPrevented).toBe(true)
      expect(view.dialog.open).toBe(true)
      expect(view.updated).not.toHaveBeenCalled()
      expect(view.closed).not.toHaveBeenCalled()
      view.props.busy = false
      await flush()
      view.dialog.dispatchEvent(new Event('cancel', { cancelable: true }))
      await flush()
      expect(view.dialog.open).toBe(false)
      expect(view.closed).toHaveBeenCalledTimes(1)
    })

    it('内容点击不会关闭，遮罩点击会关闭；Tab 在弹层内循环', async () => {
      const view = mountDialog(component, { open: true })
      await flush()
      const first = view.dialog.querySelector<HTMLButtonElement>('[aria-label="关闭"]')!
      const last = view.dialog.querySelector<HTMLButtonElement>('.last-control')!
      const input = view.dialog.querySelector('input')!
      input.click()
      expect(view.closed).not.toHaveBeenCalled()
      last.focus()
      const tab = new KeyboardEvent('keydown', { key: 'Tab', bubbles: true, cancelable: true })
      last.dispatchEvent(tab)
      expect(tab.defaultPrevented).toBe(true)
      expect(document.activeElement).toBe(first)
      const shiftTab = new KeyboardEvent('keydown', { key: 'Tab', shiftKey: true, bubbles: true, cancelable: true })
      first.dispatchEvent(shiftTab)
      expect(shiftTab.defaultPrevented).toBe(true)
      expect(document.activeElement).toBe(last)
      view.dialog.dispatchEvent(new MouseEvent('click', { bubbles: true }))
      await flush()
      expect(view.closed).toHaveBeenCalledTimes(1)
      expect(view.dialog.open).toBe(false)
    })

    it('受控关闭后再卸载已关闭弹层，不会把焦点从用户的新位置抢回', async () => {
      const opener = button('打开资料')
      const next = button('继续下一项')
      opener.focus()
      const view = mountDialog(component, { open: true })
      await flush()
      view.dialog.querySelector('input')?.focus()
      view.props.open = false
      await flush()
      expect(document.activeElement).toBe(opener)
      next.focus()
      view.unmount()
      expect(document.activeElement).toBe(next)
    })

    it('打开时卸载仍会关闭并归还焦点，始终关闭的弹层不会改变焦点', async () => {
      const opener = button('打开资料')
      opener.focus()
      const closed = mountDialog(component)
      await flush()
      expect(document.activeElement).toBe(opener)
      closed.unmount()
      expect(document.activeElement).toBe(opener)
      const opened = mountDialog(component, { open: true })
      await flush()
      expect(opened.dialog.open).toBe(true)
      opened.unmount()
      expect(opened.dialog.open).toBe(false)
      expect(document.activeElement).toBe(opener)
    })
  })
}

function transitionEnd(target: HTMLElement, propertyName = 'transform', pseudoElement = '') {
  const event = new Event('transitionend', { bubbles: true })
  Object.defineProperties(event, {
    propertyName: { value: propertyName },
    pseudoElement: { value: pseudoElement }
  })
  target.dispatchEvent(event)
}

for (const [name, component] of [
  ['UiModal', UiModal],
  ['UiDrawer', UiDrawer]
] as const) {
  describe(`${name} 离场生命周期`, () => {
    async function animatedDialog() {
      vi.useFakeTimers()
      const opener = button('打开详情')
      opener.focus()
      const view = mountDialog(component, { open: true })
      view.dialog.style.transitionProperty = 'opacity, transform'
      view.dialog.style.transitionDuration = '160ms, 240ms'
      await flush()
      return { view, opener }
    }

    it('退出完成前保留内容和模态，阻止重复操作，完成后归还焦点', async () => {
      const { view, opener } = await animatedDialog()
      view.props.open = false
      view.details.text = ''
      await flush()
      expect(view.dialog.open).toBe(true)
      expect(view.dialog.querySelector('.detail-text')?.textContent).toBe('护理资料正文')
      expect(view.dialog.contains(document.activeElement)).toBe(true)
      const action = view.dialog.querySelector<HTMLButtonElement>('.last-control')!
      action.click()
      expect(view.action).not.toHaveBeenCalled()
      transitionEnd(action)
      transitionEnd(view.dialog, 'opacity')
      transitionEnd(view.dialog, 'transform', '::backdrop')
      expect(view.dialog.open).toBe(true)
      expect(view.afterClosed).not.toHaveBeenCalled()
      transitionEnd(view.dialog)
      await flush()
      expect(view.dialog.open).toBe(false)
      expect(document.activeElement).toBe(opener)
      expect(view.afterClosed).toHaveBeenCalledTimes(1)
      expect(view.dialog.querySelector('.detail-text')?.textContent).toBe('')
    })

    it('离场中立即重新打开时取消关闭，保留原始焦点归还目标并更新内容', async () => {
      const { view, opener } = await animatedDialog()
      view.props.open = false
      await flush()
      view.props.open = true
      view.details.text = '重新打开后的资料'
      await flush()
      vi.runAllTimers()
      transitionEnd(view.dialog)
      expect(view.dialog.open).toBe(true)
      expect(showModal).toHaveBeenCalledTimes(1)
      expect(view.afterClosed).not.toHaveBeenCalled()
      expect(view.dialog.querySelector('.detail-text')?.textContent).toBe('重新打开后的资料')
      view.props.open = false
      await flush()
      transitionEnd(view.dialog)
      await flush()
      expect(document.activeElement).toBe(opener)
      expect(view.afterClosed).toHaveBeenCalledTimes(1)
    })

    it('缺少 transitionend 时最终关闭；卸载清除仍在等待的关闭回调', async () => {
      const { view } = await animatedDialog()
      view.props.open = false
      await flush()
      vi.advanceTimersByTime(240)
      expect(view.dialog.open).toBe(true)
      vi.advanceTimersByTime(50)
      await flush()
      expect(view.dialog.open).toBe(false)
      expect(view.afterClosed).toHaveBeenCalledTimes(1)
      view.props.open = true
      await flush()
      view.props.open = false
      await flush()
      view.unmount()
      vi.runAllTimers()
      expect(view.afterClosed).toHaveBeenCalledTimes(1)
      expect(view.dialog.open).toBe(false)
    })

    it('减少动态效果时直接关闭并触发 after-close，不留下遮罩等待', async () => {
      const { view, opener } = await animatedDialog()
      vi.stubGlobal('matchMedia', () => ({ matches: true }))
      view.props.open = false
      await flush()
      expect(view.dialog.open).toBe(false)
      expect(document.activeElement).toBe(opener)
      expect(view.afterClosed).toHaveBeenCalledTimes(1)
      vi.runAllTimers()
      expect(view.afterClosed).toHaveBeenCalledTimes(1)
    })

    it('立即打开又卸载时不在下一次渲染中弹出已经销毁的 dialog', async () => {
      const view = mountDialog(component, { open: true })
      view.unmount()
      await flush()
      expect(showModal).not.toHaveBeenCalled()
      expect(view.dialog.open).toBe(false)
    })
  })
}
