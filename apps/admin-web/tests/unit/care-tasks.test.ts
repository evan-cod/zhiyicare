/* eslint-disable vue/one-component-per-file -- local UiModal/UiDrawer stubs avoid native dialog dependencies */
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, nextTick, type App } from 'vue'
import { createPinia } from 'pinia'
import { useAuthStore, type Me } from '@/stores/auth'
import type { TaskView } from '@/shared/api/careTasks'
import { createCareTaskRequestGuard } from '@/features/care-tasks/composables/requestGuards'
import TaskExecutionModal from '@/ui/pages/care-tasks/components/TaskExecutionModal.vue'
import MyTasksPage from '@/ui/pages/care-tasks/MyTasksPage.vue'
import CareTaskPage from '@/ui/pages/care-tasks/CareTaskPage.vue'

const mocks = vi.hoisted(() => ({
  list: vi.fn(),
  detail: vi.fn(),
  start: vi.fn(),
  complete: vi.fn(),
  cancel: vi.fn(),
  reopen: vi.fn(),
  reassign: vi.fn(),
  caregivers: vi.fn(),
  toastError: vi.fn(),
  toastSuccess: vi.fn()
}))

vi.mock('@/shared/api/careTasks', () => ({
  careTasksApi: {
    list: mocks.list,
    detail: mocks.detail,
    start: mocks.start,
    complete: mocks.complete,
    cancel: mocks.cancel,
    reopen: mocks.reopen,
    reassign: mocks.reassign
  }
}))
vi.mock('@/shared/api/residents', () => ({ residentsApi: { caregivers: mocks.caregivers } }))
vi.mock('@/ui/composables/toast', () => ({
  toast: { error: mocks.toastError, success: mocks.toastSuccess, warning: vi.fn(), info: vi.fn() }
}))

vi.mock('@/ui/components/UiModal.vue', async () => {
  const { defineComponent, h } = await import('vue')
  return {
    default: defineComponent({
      props: { open: Boolean, title: { type: String, required: true } },
      setup(props, { slots }) {
        return () =>
          props.open
            ? h('section', { role: 'dialog', 'aria-label': props.title }, [slots.default?.(), slots.footer?.()])
            : null
      }
    })
  }
})

vi.mock('@/ui/components/UiDrawer.vue', async () => {
  const { defineComponent, h } = await import('vue')
  return {
    default: defineComponent({
      props: { open: Boolean, title: { type: String, required: true } },
      emits: ['close'],
      setup(props, { slots, emit }) {
        return () =>
          props.open
            ? h('aside', { role: 'dialog', 'aria-label': props.title }, [
                h('button', { type: 'button', onClick: () => emit('close') }, '关闭记录'),
                slots.default?.()
              ])
            : null
      }
    })
  }
})

const mountedApps: App[] = []

function mount(component: object, props: Record<string, unknown> = {}, permissions: string[] = [], userId = 7) {
  const pinia = createPinia()
  const auth = useAuthStore(pinia)
  auth.me = {
    id: userId,
    username: 'test-user',
    displayName: '测试用户',
    roles: [permissions.includes('care-task:manage') ? 'SUPERVISOR' : 'CAREGIVER'],
    permissions
  } satisfies Me

  const root = document.createElement('div')
  document.body.append(root)
  const app = createApp(component, props)
  app.use(pinia)
  app.mount(root)
  mountedApps.push(app)
  return root
}

function makeTask(overrides: Partial<TaskView> = {}): TaskView {
  return {
    id: 1,
    residentId: 11,
    residentName: '测试老人',
    careItemId: 21,
    careItemName: '翻身护理',
    planId: 31,
    windowStart: '2026-12-04T08:00:00',
    windowEnd: '2026-12-04T09:00:00',
    assigneeId: 7,
    assigneeName: '测试护理员',
    status: 'PENDING',
    version: 1,
    ...overrides
  }
}

function deferred<T>() {
  let resolve!: (value: T) => void
  const promise = new Promise<T>((done) => {
    resolve = done
  })
  return { promise, resolve }
}

async function flush() {
  for (let index = 0; index < 4; index += 1) {
    await new Promise((resolve) => setTimeout(resolve, 0))
    await nextTick()
  }
}

function buttonWithText(root: HTMLElement | SVGElement, text: string) {
  const element = root instanceof HTMLElement ? root : root.ownerSVGElement
  const button = [...(element?.querySelectorAll('button') ?? [])].find((item) => item.textContent?.includes(text))
  expect(button, `应存在按钮：${text}`).toBeDefined()
  return button as HTMLButtonElement
}

beforeEach(() => {
  vi.clearAllMocks()
  mocks.list.mockResolvedValue({ items: [], total: 0 })
  mocks.detail.mockResolvedValue({ task: makeTask(), records: [] })
  mocks.caregivers.mockResolvedValue([])
  mocks.cancel.mockResolvedValue(makeTask({ status: 'CANCELLED' }))
  mocks.reopen.mockResolvedValue(makeTask())
  mocks.reassign.mockResolvedValue(makeTask({ assigneeId: 8 }))
})

afterEach(() => {
  mountedApps.splice(0).forEach((app) => app.unmount())
  document.body.innerHTML = ''
})

describe('护理任务列表请求守卫', () => {
  it('同时核对请求代号、日期、标准化状态和页码，并支持销毁失效', () => {
    const guard = createCareTaskRequestGuard()
    const query = { date: '2026-12-04', status: '', page: 1 }
    const request = guard.capture(query)
    expect(guard.isCurrent(request, query)).toBe(true)

    query.date = '2026-12-05'
    expect(guard.isCurrent(request, query)).toBe(false)
    query.date = '2026-12-04'
    query.status = 'PENDING'
    expect(guard.isCurrent(request, query)).toBe(false)
    query.status = ''
    query.page = 2
    expect(guard.isCurrent(request, query)).toBe(false)
    query.page = 1

    const latest = guard.capture(query)
    expect(guard.isCurrent(request, query)).toBe(false)
    expect(guard.isCurrent(latest, query)).toBe(true)
    guard.invalidate()
    expect(guard.isCurrent(latest, query)).toBe(false)
  })
})

describe('新版护理任务执行', () => {
  it('开始成功而完成失败后保留填写内容，重试只调用完成接口', async () => {
    const pending = makeTask()
    const started = makeTask({ status: 'IN_PROGRESS', version: 2 })
    const completed = makeTask({ status: 'COMPLETED', version: 3 })
    const startedEvents: TaskView[] = []
    const doneEvents: number[] = []
    mocks.start.mockResolvedValue(started)
    mocks.complete.mockRejectedValueOnce(new Error('网络中断')).mockResolvedValueOnce(completed)
    const root = mount(
      TaskExecutionModal,
      {
        open: true,
        task: pending,
        onStarted: (task: TaskView) => startedEvents.push(task),
        onDone: () => doneEvents.push(1)
      },
      ['care-task:execute']
    )
    await flush()

    const note = root.querySelector('textarea') as HTMLTextAreaElement
    note.value = '保留这条执行说明'
    note.dispatchEvent(new Event('input'))
    await nextTick()
    buttonWithText(root, '提交完成').click()
    await flush()

    expect(mocks.start).toHaveBeenCalledTimes(1)
    expect(mocks.start).toHaveBeenCalledWith(pending.id)
    expect(mocks.complete).toHaveBeenNthCalledWith(1, pending.id, 'NORMAL', '保留这条执行说明')
    expect(startedEvents).toEqual([started])
    expect(note.value).toBe('保留这条执行说明')
    expect(root.textContent).toContain('任务已开始')
    expect(root.querySelector('[role="alert"]')?.textContent).toContain('网络中断')
    expect(doneEvents).toHaveLength(0)

    buttonWithText(root, '提交完成').click()
    await flush()

    expect(mocks.start).toHaveBeenCalledTimes(1)
    expect(mocks.complete).toHaveBeenCalledTimes(2)
    expect(mocks.complete).toHaveBeenNthCalledWith(2, pending.id, 'NORMAL', '保留这条执行说明')
    expect(doneEvents).toHaveLength(1)
    expect(mocks.toastSuccess).toHaveBeenCalledWith('任务已完成')
  })

  it('执行接口开始后使用服务端返回的 IN_PROGRESS 任务更新当前列表', async () => {
    const pending = makeTask()
    const started = makeTask({ status: 'IN_PROGRESS', version: 2 })
    mocks.list.mockResolvedValue({ items: [pending], total: 1 })
    mocks.start.mockResolvedValue(started)
    mocks.complete.mockRejectedValue(new Error('完成失败'))
    const root = mount(MyTasksPage, {}, ['care-task:read', 'care-task:execute'])
    await flush()

    buttonWithText(root, '执行任务').click()
    await nextTick()
    buttonWithText(root, '提交完成').click()
    await flush()

    expect(root.querySelector('.timeline')?.textContent).toContain('执行中')
    expect(root.querySelector('.timeline')?.textContent).not.toContain('执行任务')
    expect(buttonWithText(root, '填写结果')).toBeDefined()
  })
})

describe('新版我的任务', () => {
  it('忽略较早筛选请求的迟到响应，并准确区分接口总量和当前加载统计', async () => {
    const oldResponse = deferred<{ items: TaskView[]; total: number }>()
    const latestResponse = deferred<{ items: TaskView[]; total: number }>()
    mocks.list.mockReset()
    mocks.list.mockImplementationOnce(() => oldResponse.promise).mockImplementationOnce(() => latestResponse.promise)
    const root = mount(MyTasksPage, {}, ['care-task:read', 'care-task:execute'])
    await nextTick()

    const select = root.querySelector('select[aria-label="我的任务状态"]') as HTMLSelectElement
    select.value = 'PENDING'
    select.dispatchEvent(new Event('change'))
    await nextTick()
    expect(mocks.list).toHaveBeenCalledTimes(2)
    expect(mocks.list.mock.calls[1][0]).toMatchObject({ status: 'PENDING', page: 1, size: 100 })

    latestResponse.resolve({ items: [makeTask({ id: 2, residentName: '最新响应老人' })], total: 120 })
    await flush()
    expect(root.textContent).toContain('最新响应老人')
    expect(root.textContent).toContain('共 120 项')
    expect(root.textContent).toContain('本页 1 项')
    expect(root.querySelector('[role="progressbar"]')?.getAttribute('aria-label')).toContain('当前筛选结果')

    oldResponse.resolve({
      items: [makeTask({ id: 1, residentName: '过期响应老人', status: 'COMPLETED' })],
      total: 1
    })
    await flush()
    expect(root.textContent).toContain('最新响应老人')
    expect(root.textContent).not.toContain('过期响应老人')
    expect(buttonWithText(root, '刷新').disabled).toBe(false)
  })

  it('仅本人且具备执行权限的待执行或执行中任务显示执行入口', async () => {
    mocks.list.mockResolvedValue({
      items: [makeTask({ id: 1 }), makeTask({ id: 2, assigneeId: 99 }), makeTask({ id: 3, status: 'COMPLETED' })],
      total: 3
    })
    const noPermission = mount(MyTasksPage, {}, ['care-task:read'])
    await flush()
    expect(
      [...noPermission.querySelectorAll('button')].some((button) => button.textContent?.includes('执行任务'))
    ).toBe(false)

    const owner = mount(MyTasksPage, {}, ['care-task:read', 'care-task:execute'])
    await flush()
    const executeButtons = [...owner.querySelectorAll('button')].filter((button) =>
      button.textContent?.includes('执行任务')
    )
    expect(executeButtons).toHaveLength(1)
    expect(executeButtons[0].getAttribute('aria-label')).toBe('执行：测试老人 的 翻身护理 任务')
  })

  it('非责任人可查看执行记录，记录抽屉具有可访问名称并展示后端记录', async () => {
    mocks.list.mockResolvedValue({ items: [makeTask()], total: 1 })
    mocks.detail.mockResolvedValue({
      task: makeTask({ status: 'COMPLETED' }),
      records: [
        {
          id: 91,
          action: 'COMPLETE',
          operatorName: '测试护理员',
          result: 'NORMAL',
          note: '情况正常',
          occurredAt: '2026-12-04T09:00:00'
        }
      ]
    })
    const root = mount(MyTasksPage, {}, ['care-task:read'], 99)
    await flush()

    buttonWithText(root, '执行记录').click()
    await flush()
    const drawer = root.querySelector('[role="dialog"][aria-label="任务执行记录"]')
    expect(drawer).not.toBeNull()
    expect(drawer?.textContent).toContain('COMPLETE')
    expect(drawer?.textContent).toContain('情况正常')
    expect(drawer?.textContent).toContain('测试护理员')
  })

  it('记录详情只接受最后一次请求的响应，关闭后迟到响应不重开抽屉', async () => {
    const first = deferred<{ task: TaskView; records: [] }>()
    const second = deferred<{ task: TaskView; records: [] }>()
    mocks.list.mockResolvedValue({
      items: [makeTask({ id: 1 }), makeTask({ id: 2, residentName: '第二位老人' })],
      total: 2
    })
    mocks.detail.mockReset()
    mocks.detail.mockImplementationOnce(() => first.promise).mockImplementationOnce(() => second.promise)
    const root = mount(MyTasksPage, {}, ['care-task:read'])
    await flush()

    const recordButtons = [...root.querySelectorAll('button')].filter((button) =>
      button.textContent?.includes('执行记录')
    )
    recordButtons[0].click()
    await nextTick()
    recordButtons[1].click()
    second.resolve({ task: makeTask({ id: 2, residentName: '第二位老人' }), records: [] })
    await flush()
    expect(root.querySelector('[role="dialog"][aria-label="任务执行记录"]')?.textContent).toContain('第二位老人')

    buttonWithText(root, '关闭记录').click()
    await nextTick()
    expect(root.querySelector('[role="dialog"][aria-label="任务执行记录"]')).toBeNull()

    first.resolve({ task: makeTask({ id: 1, residentName: '过期老人' }), records: [] })
    await flush()
    expect(root.textContent).not.toContain('过期老人')
  })
})

describe('新版主管护理任务', () => {
  it('无管理权限时隐藏管理操作且不查询护理员', async () => {
    mocks.list.mockResolvedValue({ items: [makeTask()], total: 1 })
    const root = mount(CareTaskPage, {}, ['care-task:read'])
    await flush()

    expect(root.textContent).toContain('查看本人当日任务与执行状态')
    expect(root.querySelector('button[aria-label^="取消 "]')).toBeNull()
    expect(root.querySelector('button[aria-label^="改派 "]')).toBeNull()
    expect(mocks.caregivers).not.toHaveBeenCalled()
  })

  it('有权限操作提供老人与护理项目上下文，并完成取消、重开和改派', async () => {
    const tasks = [makeTask(), makeTask({ id: 2, status: 'CANCELLED' })]
    mocks.list.mockResolvedValue({ items: tasks, total: tasks.length })
    mocks.caregivers.mockResolvedValue([{ id: 8, displayName: '新护理员', username: 'care8' }])
    const root = mount(CareTaskPage, {}, ['care-task:read', 'care-task:manage'])
    await flush()

    expect(mocks.caregivers).toHaveBeenCalledTimes(1)
    const cancelButton = root.querySelector('button[aria-label="取消 测试老人 的 翻身护理 任务"]') as HTMLButtonElement
    const reopenButton = root.querySelector('button[aria-label="重开 测试老人 的 翻身护理 任务"]') as HTMLButtonElement
    const reassignButtons = root.querySelectorAll('button[aria-label="改派 测试老人 的 翻身护理 任务"]')
    expect(cancelButton).not.toBeNull()
    expect(reopenButton).not.toBeNull()
    expect(reassignButtons).toHaveLength(2)

    cancelButton.click()
    await nextTick()
    const reason = root.querySelector('textarea[aria-label="任务取消原因"]') as HTMLTextAreaElement
    reason.value = '老人外出'
    reason.dispatchEvent(new Event('input'))
    buttonWithText(root, '确认取消').click()
    await flush()
    expect(mocks.cancel).toHaveBeenCalledWith(1, '老人外出')

    reopenButton.click()
    await flush()
    expect(mocks.reopen).toHaveBeenCalledWith(2)

    reassignButtons[0].click()
    await nextTick()
    const caregiver = root.querySelector('select[aria-label="改派护理员"]') as HTMLSelectElement
    caregiver.value = '8'
    caregiver.dispatchEvent(new Event('change'))
    buttonWithText(root, '确认改派').click()
    await flush()
    expect(mocks.reassign).toHaveBeenCalledWith(1, 8)
    expect(mocks.toastSuccess).toHaveBeenCalledWith('已改派')
  })

  it('日期、状态和页码变化使旧响应失效，并保留最新页加载状态', async () => {
    const first = deferred<{ items: TaskView[]; total: number }>()
    const second = deferred<{ items: TaskView[]; total: number }>()
    mocks.list.mockReset()
    mocks.list.mockImplementationOnce(() => first.promise).mockImplementationOnce(() => second.promise)
    mocks.caregivers.mockResolvedValue([])
    const root = mount(CareTaskPage, {}, ['care-task:read', 'care-task:manage'])
    await nextTick()

    const status = root.querySelector('select[aria-label="任务状态"]') as HTMLSelectElement
    status.value = 'PENDING'
    status.dispatchEvent(new Event('change'))
    await nextTick()
    expect(mocks.list).toHaveBeenCalledTimes(2)
    expect(mocks.list.mock.calls[1][0]).toMatchObject({ status: 'PENDING', page: 1, size: 30 })

    second.resolve({ items: [makeTask({ id: 2, residentName: '最新页老人' })], total: 120 })
    await flush()
    expect(root.textContent).toContain('共 120 项')
    expect(root.textContent).toContain('本页 1 项')

    const third = deferred<{ items: TaskView[]; total: number }>()
    mocks.list.mockImplementationOnce(() => third.promise)
    buttonWithText(root, '下一页').click()
    await nextTick()
    expect(mocks.list.mock.calls[2][0]).toMatchObject({ status: 'PENDING', page: 2, size: 30 })

    first.resolve({ items: [makeTask({ id: 1, residentName: '过期页老人' })], total: 1 })
    await flush()
    expect(root.textContent).not.toContain('过期页老人')
    third.resolve({ items: [makeTask({ id: 3, residentName: '第二页老人' })], total: 120 })
    await flush()
    expect(root.textContent).toContain('第二页老人')
    expect(root.textContent).toContain('第 2 / 4 页')
    expect(buttonWithText(root, '刷新').disabled).toBe(false)
  })
})

it('逾期链接跨日期查询，第二页保持筛选，隐藏完成与取消状态', async () => {
  mocks.list.mockResolvedValue({ items: [makeTask()], total: 120 })
  const root = mount(MyTasksPage, { overdue: true }, ['care-task:read', 'care-task:execute'])
  await flush()
  expect(mocks.list).toHaveBeenCalledWith({ overdue: true, status: undefined, page: 1, size: 100 })
  expect(root.querySelector('input[type="date"]')).toBeNull()
  expect(root.querySelector('option[value="COMPLETED"]')).toBeNull()
  buttonWithText(root, '下一页').click()
  await flush()
  expect(mocks.list).toHaveBeenLastCalledWith({ overdue: true, status: undefined, page: 2, size: 100 })
})
