import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, defineComponent, h, nextTick, type App } from 'vue'
import { createPinia } from 'pinia'
import { useAuthStore, type Me } from '@/stores/auth'
import type { Resident } from '@/shared/api/residents'
import type { BatchResponse } from '@/shared/api/careTasks'
import type { CareItem, CarePlan } from '@/features/care-plans/api/carePlans'
import {
  createBlankPlanItem,
  createPlanDraft,
  createPlanPayload,
  defaultGenerationRange,
  useCarePlans
} from '@/features/care-plans/composables/useCarePlans'

const mocks = vi.hoisted(() => ({
  items: vi.fn(),
  byResident: vi.fn(),
  create: vi.fn(),
  publish: vi.fn(),
  listResidents: vi.fn(),
  batch: vi.fn(),
  confirm: vi.fn(),
  success: vi.fn(),
  error: vi.fn(),
  warning: vi.fn()
}))

const fixedNow = () => new Date('2026-12-04T12:00:00.000Z')

function resident(id: number, name = `老人 ${id}`): Resident {
  return {
    id,
    residentNo: `R-${String(id).padStart(3, '0')}`,
    name,
    gender: 'OTHER',
    status: 'ACTIVE',
    caregivers: []
  }
}

function careItem(id: number, name = `项目 ${id}`): CareItem {
  return { id, code: `C-${id}`, name, status: 'ENABLED' }
}

function plan(id: number, overrides: Partial<CarePlan> = {}): CarePlan {
  return {
    id,
    residentId: 1,
    versionNo: id,
    status: 'DRAFT',
    startDate: '2026-12-04',
    items: [],
    ...overrides
  }
}

function batchResult(overrides: Partial<BatchResponse> = {}): BatchResponse {
  return {
    totalResidents: 1,
    totalCreated: 7,
    totalExisting: 0,
    totalFailed: 0,
    results: [
      {
        residentId: 1,
        residentName: '老人 1',
        outcome: 'CREATED',
        created: 7,
        existing: 0,
        failed: 0,
        message: '已生成'
      }
    ],
    ...overrides
  }
}

function residentPage(items: Resident[]) {
  return { items, page: 1, size: 100, total: items.length }
}

function deferred<T>() {
  let resolve!: (value: T) => void
  let reject!: (reason: Error) => void
  const promise = new Promise<T>((done, fail) => {
    resolve = done
    reject = fail
  })
  return { promise, resolve, reject }
}

async function flush() {
  for (let index = 0; index < 10; index += 1) {
    await Promise.resolve()
    await nextTick()
  }
}

type WorkspaceState = ReturnType<typeof useCarePlans>
const mounted: Array<{ app: App; root: HTMLElement }> = []

function mountWorkspace({ permissions = ['care-plan:manage', 'care-task:create'] }: { permissions?: string[] } = {}) {
  const pinia = createPinia()
  const auth = useAuthStore(pinia)
  auth.me = {
    id: 1,
    username: 'care-plan-test',
    displayName: '测试用户',
    roles: ['SUPERVISOR'],
    permissions
  } satisfies Me

  let state!: WorkspaceState
  const Host = defineComponent({
    setup() {
      state = useCarePlans({
        plansApi: {
          items: mocks.items,
          byResident: mocks.byResident,
          create: mocks.create,
          publish: mocks.publish
        },
        residentsApi: { list: mocks.listResidents },
        tasksApi: { batch: mocks.batch },
        notifications: { success: mocks.success, error: mocks.error, warning: mocks.warning },
        now: fixedNow,
        confirmPublish: mocks.confirm
      })
      return () => h('div')
    }
  })
  const root = document.createElement('div')
  document.body.append(root)
  const app = createApp(Host)
  app.use(pinia)
  app.mount(root)
  const record = { app, root }
  mounted.push(record)

  return {
    state,
    auth,
    unmount() {
      const index = mounted.indexOf(record)
      if (index >= 0) mounted.splice(index, 1)
      app.unmount()
      root.remove()
    }
  }
}

beforeEach(() => {
  vi.resetAllMocks()
  mocks.items.mockResolvedValue([careItem(10, '晨间护理'), careItem(20, '午间巡护')])
  mocks.listResidents.mockResolvedValue(residentPage([resident(1)]))
  mocks.byResident.mockResolvedValue([])
  mocks.create.mockResolvedValue({ id: 99 })
  mocks.publish.mockResolvedValue(undefined)
  mocks.batch.mockResolvedValue(batchResult())
  mocks.confirm.mockReturnValue(true)
})

afterEach(() => {
  while (mounted.length) {
    const record = mounted.pop()!
    record.app.unmount()
    record.root.remove()
  }
})

describe('护理计划纯表单逻辑', () => {
  it('草稿和新增项目保留原默认值，创建请求体只包含原接口字段', () => {
    const draft = createPlanDraft([careItem(10), careItem(20)], fixedNow())
    expect(draft).toEqual({
      startDate: '2026-12-04',
      endDate: '',
      note: '',
      items: [{ careItemId: 10, frequency: '每日一次', timeSlots: '08:00', assigneeId: null }]
    })
    expect(createBlankPlanItem()).toEqual({
      careItemId: 0,
      frequency: '每日一次',
      timeSlots: '08:00',
      assigneeId: null
    })
    expect(createPlanDraft([], fixedNow()).items[0]?.careItemId).toBe(0)

    draft.items = [
      {
        id: 88,
        careItemId: 20,
        careItemName: '展示名称不提交',
        frequency: '每日两次',
        timeSlots: '08:00,20:00',
        assigneeId: null,
        note: '项目备注不提交'
      }
    ]
    expect(createPlanPayload(7, draft)).toStrictEqual({
      residentId: 7,
      startDate: '2026-12-04',
      endDate: undefined,
      note: undefined,
      items: [{ careItemId: 20, frequency: '每日两次', timeSlots: '08:00,20:00', assigneeId: undefined }]
    })

    draft.endDate = '2026-12-31'
    draft.note = '注意翻身'
    draft.items[0]!.assigneeId = 6
    expect(createPlanPayload(7, draft)).toStrictEqual({
      residentId: 7,
      startDate: '2026-12-04',
      endDate: '2026-12-31',
      note: '注意翻身',
      items: [{ careItemId: 20, frequency: '每日两次', timeSlots: '08:00,20:00', assigneeId: 6 }]
    })
  })

  it('任务生成范围从今天开始到第六天，覆盖七天', () => {
    expect(defaultGenerationRange(fixedNow())).toEqual({ fromDate: '2026-12-04', toDate: '2026-12-10' })
  })

  it.each([
    ['2026-12-15T15:59:59Z', '2026-12-15', '2026-12-21'],
    ['2026-12-15T16:00:00Z', '2026-12-16', '2026-12-22']
  ])('上海机构日期从 %s 计算', (instant, fromDate, toDate) => {
    expect(defaultGenerationRange(new Date(instant))).toEqual({ fromDate, toDate })
  })
})

describe('useCarePlans 老人与计划读取', () => {
  it('读取在册老人并优先选中首个已有计划者，单个探测失败不打断选择', async () => {
    mocks.listResidents.mockResolvedValue(residentPage([resident(1), resident(2), resident(3)]))
    const existing = plan(8, { residentId: 2, status: 'ACTIVE' })
    mocks.byResident.mockImplementation(async (id: number) => {
      if (id === 1) throw new Error('候选计划读取失败')
      if (id === 2) return [existing]
      return []
    })

    const { state } = mountWorkspace()
    await flush()

    expect(mocks.listResidents).toHaveBeenCalledWith({ status: 'ACTIVE', size: 100 })
    expect(state.selectedResident.value).toBe(2)
    expect(state.plans.value).toEqual([existing])
    expect(state.residentsError.value).toBe('')
    expect(mocks.error).not.toHaveBeenCalled()
  })

  it('老人列表错误保留原错误消息并允许重试', async () => {
    mocks.listResidents.mockRejectedValueOnce(new Error('老人服务不可用'))
    const { state } = mountWorkspace()
    await flush()

    expect(state.residentsError.value).toBe('老人服务不可用')
    expect(mocks.error).toHaveBeenCalledWith('老人服务不可用')

    mocks.listResidents.mockResolvedValueOnce(residentPage([resident(4)]))
    await state.loadResidents()
    await flush()
    expect(state.selectedResident.value).toBe(4)
    expect(state.residentsError.value).toBe('')
    expect(state.residentsLoading.value).toBe(false)
  })

  it('默认探测期间用户已主动选择时不被迟到的候选覆盖', async () => {
    const firstProbe = deferred<CarePlan[]>()
    const secondProbe = deferred<CarePlan[]>()
    mocks.listResidents.mockResolvedValue(residentPage([resident(1), resident(2)]))
    mocks.byResident.mockImplementation((id: number) => (id === 1 ? firstProbe.promise : secondProbe.promise))

    const { state } = mountWorkspace()
    await flush()
    expect(mocks.byResident).toHaveBeenCalledTimes(2)

    state.selectedResident.value = 2
    await nextTick()
    firstProbe.resolve([plan(1)])
    secondProbe.resolve([])
    await flush()

    expect(state.selectedResident.value).toBe(2)
  })

  it('快速切换老人时只接受最后一次计划响应，过期错误不清除加载态或弹错误', async () => {
    const { state } = mountWorkspace()
    await flush()
    expect(state.selectedResident.value).toBe(1)

    const first = deferred<CarePlan[]>()
    const second = deferred<CarePlan[]>()
    mocks.byResident.mockReturnValueOnce(first.promise).mockReturnValueOnce(second.promise)
    void state.loadPlans()
    state.selectedResident.value = 2
    await nextTick()

    const latest = plan(2, { residentId: 2 })
    second.resolve([latest])
    await flush()
    expect(state.plans.value).toEqual([latest])
    expect(state.loading.value).toBe(false)

    first.reject(new Error('过期计划错误'))
    await flush()
    expect(state.plans.value).toEqual([latest])
    expect(state.planError.value).toBe('')
    expect(mocks.error).not.toHaveBeenCalled()
  })

  it('连续刷新老人列表只采用最新响应', async () => {
    const { state } = mountWorkspace()
    await flush()
    state.selectedResident.value = null
    await nextTick()

    const first = deferred<ReturnType<typeof residentPage>>()
    const second = deferred<ReturnType<typeof residentPage>>()
    mocks.listResidents.mockReturnValueOnce(first.promise).mockReturnValueOnce(second.promise)
    void state.loadResidents()
    void state.loadResidents()
    second.resolve(residentPage([resident(9)]))
    await flush()
    expect(state.selectedResident.value).toBe(9)

    first.resolve(residentPage([resident(8)]))
    await flush()
    expect(state.residents.value.map((item) => item.id)).toEqual([9])
    expect(state.selectedResident.value).toBe(9)
    expect(state.residentsLoading.value).toBe(false)
  })
})

describe('useCarePlans 草稿与发布', () => {
  it('无管理权限或无老人时不打开草稿；空项目保留警告且不请求创建', async () => {
    const readOnly = mountWorkspace({ permissions: ['care-task:create'] })
    await flush()
    readOnly.state.openCreate()
    expect(readOnly.state.createVisible.value).toBe(false)
    expect(await readOnly.state.submitPlan()).toBe(false)
    readOnly.unmount()

    const { state } = mountWorkspace()
    await flush()
    state.openCreate()
    state.form.value.items = []
    expect(await state.submitPlan()).toBe(false)
    expect(mocks.create).not.toHaveBeenCalled()
    expect(mocks.warning).toHaveBeenCalledWith('至少一个护理项目')
    expect(state.createError.value).toBe('至少一个护理项目')
  })

  it('创建草稿保留请求参数、成功状态和刷新行为', async () => {
    const { state } = mountWorkspace()
    await flush()
    mocks.byResident.mockClear()
    state.openCreate()
    state.form.value.note = '夜班重点巡护'
    state.form.value.items[0]!.frequency = '每日两次'

    expect(await state.submitPlan()).toBe(true)
    expect(mocks.create).toHaveBeenCalledWith({
      residentId: 1,
      startDate: '2026-12-04',
      endDate: undefined,
      note: '夜班重点巡护',
      items: [{ careItemId: 10, frequency: '每日两次', timeSlots: '08:00', assigneeId: undefined }]
    })
    expect(state.createVisible.value).toBe(false)
    expect(mocks.success).toHaveBeenCalledWith('草稿已创建')
    await flush()
    expect(mocks.byResident).toHaveBeenCalledWith(1)
    expect(state.saving.value).toBe(false)
  })

  it('创建失败保留弹窗、后端错误和可重试状态；关闭后忽略迟到成功', async () => {
    mocks.create.mockRejectedValueOnce(new Error('护理项目已停用'))
    const { state } = mountWorkspace()
    await flush()
    state.openCreate()
    expect(await state.submitPlan()).toBe(false)
    expect(state.createVisible.value).toBe(true)
    expect(state.createError.value).toBe('护理项目已停用')
    expect(mocks.error).toHaveBeenCalledWith('护理项目已停用')
    expect(state.saving.value).toBe(false)

    const pending = deferred<{ id: number }>()
    mocks.create.mockReturnValueOnce(pending.promise)
    mocks.byResident.mockClear()
    const request = state.submitPlan()
    expect(state.saving.value).toBe(true)
    state.closeCreate()
    pending.resolve({ id: 100 })
    expect(await request).toBe(false)
    await flush()
    expect(mocks.success).not.toHaveBeenCalled()
    expect(mocks.byResident).not.toHaveBeenCalled()
  })

  it('发布要求 DRAFT 和管理权限，取消确认不调用接口', async () => {
    const readOnly = mountWorkspace({ permissions: ['care-task:create'] })
    await flush()
    expect(await readOnly.state.publish(plan(1))).toBe(false)
    expect(mocks.confirm).not.toHaveBeenCalled()
    readOnly.unmount()

    const { state } = mountWorkspace()
    await flush()
    mocks.confirm.mockReturnValue(false)

    expect(await state.publish(plan(1, { status: 'ACTIVE' }))).toBe(false)
    expect(await state.publish(plan(2))).toBe(false)
    expect(mocks.confirm).toHaveBeenCalledTimes(1)
    expect(mocks.publish).not.toHaveBeenCalled()
  })

  it('发布成功使用原计划 ID 并刷新；失败保留后端消息', async () => {
    const { state } = mountWorkspace()
    await flush()
    mocks.byResident.mockClear()
    const draft = plan(12)

    expect(await state.publish(draft)).toBe(true)
    expect(mocks.confirm).toHaveBeenCalledWith('发布后同老人其它已发布计划将归档，确认继续？')
    expect(mocks.publish).toHaveBeenCalledWith(12)
    expect(mocks.success).toHaveBeenCalledWith('已发布')
    await flush()
    expect(mocks.byResident).toHaveBeenCalledWith(1)
    expect(state.publishingPlanId.value).toBeNull()

    mocks.publish.mockRejectedValueOnce(new Error('版本已变化'))
    expect(await state.publish(draft)).toBe(false)
    expect(state.publishError.value).toBe('版本已变化')
    expect(mocks.error).toHaveBeenCalledWith('版本已变化')
  })
})

describe('useCarePlans 任务生成', () => {
  it('只允许有权限的 ACTIVE 计划打开生成弹窗', async () => {
    const readOnly = mountWorkspace({ permissions: ['care-plan:manage'] })
    await flush()
    const active = plan(1, { status: 'ACTIVE' })
    readOnly.state.openGenerate(active)
    expect(readOnly.state.generateVisible.value).toBe(false)
    expect(await readOnly.state.doGenerate()).toBe(false)
    readOnly.unmount()

    const { state } = mountWorkspace()
    await flush()
    state.openGenerate(plan(2))
    expect(state.generateVisible.value).toBe(false)
    expect(mocks.batch).not.toHaveBeenCalled()
  })

  it('ACTIVE 计划使用原批量接口参数并保留完整成功结果', async () => {
    const { state } = mountWorkspace()
    await flush()
    const active = plan(15, { status: 'ACTIVE' })
    state.openGenerate(active)

    expect(state.generateVisible.value).toBe(true)
    expect(state.generateForm.value).toEqual({ planId: 15, fromDate: '2026-12-04', toDate: '2026-12-10' })
    expect(state.batchResult.value).toBeNull()

    expect(await state.doGenerate()).toBe(true)
    expect(mocks.batch).toHaveBeenCalledWith(15, '2026-12-04', '2026-12-10')
    expect(state.batchResult.value).toEqual(batchResult())
    expect(mocks.success).toHaveBeenCalledWith('生成完成：新建 7，已存在 0')
    expect(mocks.warning).not.toHaveBeenCalled()
    expect(state.generating.value).toBe(false)
  })

  it('部分批量失败保留逐老人结果和原警告文案', async () => {
    const partial = batchResult({
      totalCreated: 3,
      totalExisting: 2,
      totalFailed: 2,
      results: [
        {
          residentId: 1,
          residentName: '老人 1',
          outcome: 'PARTIAL',
          created: 3,
          existing: 2,
          failed: 2,
          errorCode: 'INVALID_TIME',
          message: '两天执行时间无效'
        }
      ]
    })
    mocks.batch.mockResolvedValue(partial)
    const { state } = mountWorkspace()
    await flush()
    state.openGenerate(plan(15, { status: 'ACTIVE' }))

    expect(await state.doGenerate()).toBe(true)
    expect(state.batchResult.value).toEqual(partial)
    expect(mocks.warning).toHaveBeenCalledWith('部分完成：新建 3，已存在 2，失败 2')
    expect(mocks.success).not.toHaveBeenCalled()
  })

  it('生成失败保留后端错误；关闭后迟到结果不会覆盖下一次状态', async () => {
    mocks.batch.mockRejectedValueOnce(new Error('生成锁未获取'))
    const { state } = mountWorkspace()
    await flush()
    state.openGenerate(plan(15, { status: 'ACTIVE' }))
    expect(await state.doGenerate()).toBe(false)
    expect(state.generateError.value).toBe('生成锁未获取')
    expect(mocks.error).toHaveBeenCalledWith('生成锁未获取')

    const pending = deferred<BatchResponse>()
    mocks.batch.mockReturnValueOnce(pending.promise)
    const request = state.doGenerate()
    state.closeGenerate()
    pending.resolve(batchResult())
    expect(await request).toBe(false)
    await flush()
    expect(state.batchResult.value).toBeNull()
    expect(mocks.success).not.toHaveBeenCalled()
  })

  it('卸载后使计划与批量生成的迟到响应失效', async () => {
    const { state, unmount } = mountWorkspace()
    await flush()
    const pendingPlans = deferred<CarePlan[]>()
    const pendingBatch = deferred<BatchResponse>()
    mocks.byResident.mockReturnValueOnce(pendingPlans.promise)
    mocks.batch.mockReturnValueOnce(pendingBatch.promise)

    void state.loadPlans()
    state.openGenerate(plan(15, { status: 'ACTIVE' }))
    const generation = state.doGenerate()
    unmount()
    pendingPlans.resolve([plan(1)])
    pendingBatch.resolve(batchResult())
    await generation
    await flush()

    expect(state.plans.value).toEqual([])
    expect(state.batchResult.value).toBeNull()
    expect(state.planError.value).toBe('')
    expect(state.generateError.value).toBe('')
    expect(mocks.success).not.toHaveBeenCalled()
  })
})
