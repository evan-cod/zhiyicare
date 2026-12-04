import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, defineComponent, h, nextTick, type App } from 'vue'
import { createPinia } from 'pinia'
import { useAuthStore, type Me } from '@/stores/auth'
import type { TaskDetail, TaskView } from '@/shared/api/careTasks'
import type { PageResult } from '@/shared/types'
import { todayIso } from '@/shared/types'
import type { Charts, Overview } from '@/features/dashboard/api/dashboard'
import { filterTodayTasks, useDashboard } from '@/features/dashboard/composables/useDashboard'

const mocks = vi.hoisted(() => ({
  overview: vi.fn(),
  charts: vi.fn(),
  list: vi.fn(),
  detail: vi.fn(),
  currentAdmission: vi.fn()
}))

vi.mock('@/features/dashboard/api/dashboard', () => ({
  dashboardApi: { overview: mocks.overview, charts: mocks.charts }
}))
vi.mock('@/shared/api/careTasks', () => ({
  careTasksApi: { list: mocks.list, detail: mocks.detail }
}))
vi.mock('@/shared/api/residents', () => ({
  residentsApi: { currentAdmission: mocks.currentAdmission }
}))

function makeOverview(overrides: Partial<Overview> = {}): Overview {
  return {
    scope: 'ALL',
    dataAsOf: '2026-12-04T08:00:00',
    totalResidents: 8,
    activeResidents: 6,
    totalBeds: 10,
    occupiedBeds: 4,
    freeBeds: 6,
    todayTotalTasks: 4,
    todayPendingTasks: 1,
    todayInProgressTasks: 1,
    todayCompletedTasks: 2,
    todayCancelledTasks: 0,
    caregiversCount: 3,
    ...overrides
  }
}

function makeCharts(label = '一号楼'): Charts {
  return {
    taskTrend: [{ date: '2026-12-04', total: 4, completed: 2 }],
    bedUsage: [{ buildingId: 1, buildingName: label, total: 10, occupied: 4 }]
  }
}

function makeTask(id: number, overrides: Partial<TaskView> = {}): TaskView {
  return {
    id,
    residentId: id + 100,
    residentName: `老人 ${id}`,
    careItemId: id + 200,
    careItemName: `护理 ${id}`,
    planId: id + 300,
    windowStart: '2026-12-04T08:00:00',
    windowEnd: '2026-12-04T09:00:00',
    assigneeId: 7,
    assigneeName: '护理员',
    status: 'PENDING',
    version: 1,
    ...overrides
  }
}

function makeDetail(task: TaskView): TaskDetail {
  return { task, records: [] }
}

function page(items: TaskView[]): PageResult<TaskView> {
  return { items, page: 1, size: 5, total: items.length }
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
  for (let index = 0; index < 8; index += 1) {
    await Promise.resolve()
    await nextTick()
  }
}

type DashboardState = ReturnType<typeof useDashboard>
const mounted: Array<{ app: App; root: HTMLElement }> = []

function mountDashboard({
  permissions = ['care-task:read', 'admission:read'],
  roles = ['SUPERVISOR'],
  userId = 1
}: { permissions?: string[]; roles?: string[]; userId?: number } = {}) {
  const pinia = createPinia()
  const auth = useAuthStore(pinia)
  auth.me = {
    id: userId,
    username: 'dashboard-test',
    displayName: '测试用户',
    roles,
    permissions
  } satisfies Me

  let state!: DashboardState
  const Host = defineComponent({
    setup() {
      state = useDashboard()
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
  mocks.overview.mockResolvedValue(makeOverview())
  mocks.charts.mockResolvedValue(makeCharts())
  mocks.list.mockResolvedValue(page([]))
  mocks.detail.mockImplementation(async (id: number) => makeDetail(makeTask(id)))
  mocks.currentAdmission.mockResolvedValue(null)
})

afterEach(() => {
  while (mounted.length) {
    const record = mounted.pop()!
    record.app.unmount()
    record.root.remove()
  }
})

describe('filterTodayTasks', () => {
  it('仅搜索传入的当前任务，保留去空格、忽略大小写和跨字段匹配语义', () => {
    const tasks = [
      makeTask(1, { residentName: 'Alice', careItemName: 'Vital Signs' }),
      makeTask(2, { residentName: '张奶奶', careItemName: '翻身护理' }),
      makeTask(3, { residentName: undefined, careItemName: undefined })
    ]

    expect(filterTodayTasks(tasks, '')).toBe(tasks)
    expect(filterTodayTasks(tasks, '   ')).toBe(tasks)
    expect(filterTodayTasks(tasks, '  ALICE vital  ')).toEqual([tasks[0]])
    expect(filterTodayTasks(tasks, '张奶奶')).toEqual([tasks[1]])
    expect(filterTodayTasks(tasks, '不存在')).toEqual([])
    expect(filterTodayTasks(tasks.slice(0, 2), '护理 3')).toEqual([])
    expect(tasks.map((task) => task.id)).toEqual([1, 2, 3])
  })
})

describe('useDashboard', () => {
  it('挂载时并行读取统计和七天趋势，并独立读取当前五项今日任务', async () => {
    mountDashboard()
    await flush()

    expect(mocks.overview).toHaveBeenCalledTimes(1)
    expect(mocks.charts).toHaveBeenCalledWith(7)
    expect(mocks.list).toHaveBeenCalledWith({ date: todayIso(), status: undefined, page: 1, size: 5 })
  })

  it('按原规则计算完成率、床位率和角色入口', async () => {
    const { state, auth } = mountDashboard()
    await flush()

    state.overview.value = makeOverview({ todayTotalTasks: 3, todayCompletedTasks: 2, totalBeds: 3, occupiedBeds: 1 })
    expect(state.completionRate.value).toBe(67)
    expect(state.bedRate.value).toBe(33)

    state.overview.value = makeOverview({ todayTotalTasks: 0, todayCompletedTasks: 0, totalBeds: 0, occupiedBeds: 0 })
    expect(state.completionRate.value).toBe(0)
    expect(state.bedRate.value).toBe(0)

    auth.me = { ...auth.me!, roles: ['CAREGIVER'] }
    expect(state.taskPath.value).toBe('/my-tasks')
    auth.me = { ...auth.me!, roles: ['ADMIN'] }
    expect(state.taskPath.value).toBe('/care-tasks')
  })

  it('无任务权限时不请求任务或床位标签', async () => {
    const { state } = mountDashboard({ permissions: [], roles: ['ADMIN'] })
    await flush()
    await state.loadTasks()

    expect(mocks.list).not.toHaveBeenCalled()
    expect(mocks.currentAdmission).not.toHaveBeenCalled()
    expect(state.canSeeBed.value).toBe(false)
  })

  it('有任务权限但无入住权限时不发起床位标签请求', async () => {
    mocks.list.mockResolvedValue(page([makeTask(1)]))
    const { state } = mountDashboard({ permissions: ['care-task:read'], roles: ['CAREGIVER'] })
    await flush()

    expect(mocks.list).toHaveBeenCalledTimes(1)
    expect(mocks.currentAdmission).not.toHaveBeenCalled()
    expect(state.canSeeBed.value).toBe(false)
    expect(state.bedLabels.value).toEqual({})
  })

  it('按老人去重读取床位，并保留未入住与单项失败的标签', async () => {
    mocks.list.mockResolvedValue(
      page([
        makeTask(1, { residentId: 11 }),
        makeTask(2, { residentId: 11 }),
        makeTask(3, { residentId: 22 }),
        makeTask(4, { residentId: 33 })
      ])
    )
    mocks.currentAdmission.mockImplementation(async (id: number) => {
      if (id === 11) return { bedLabel: 'A-101' }
      if (id === 22) throw new Error('入住查询失败')
      return null
    })
    const { state } = mountDashboard()
    await flush()

    expect(mocks.currentAdmission.mock.calls.map(([id]) => id).sort()).toEqual([11, 22, 33])
    expect(state.bedLabels.value).toEqual({ 11: 'A-101', 22: '暂不可用', 33: '未入住' })
  })

  it('统计与趋势只接受最后一次刷新的响应，过期错误不会覆盖新结果', async () => {
    const { state } = mountDashboard()
    await flush()
    const firstOverview = deferred<Overview>()
    const secondOverview = deferred<Overview>()
    const firstCharts = deferred<Charts>()
    const secondCharts = deferred<Charts>()
    mocks.overview.mockReturnValueOnce(firstOverview.promise).mockReturnValueOnce(secondOverview.promise)
    mocks.charts.mockReturnValueOnce(firstCharts.promise).mockReturnValueOnce(secondCharts.promise)

    void state.load()
    void state.load()
    const latestOverview = makeOverview({ totalResidents: 99 })
    const latestCharts = makeCharts('最新楼栋')
    secondOverview.resolve(latestOverview)
    secondCharts.resolve(latestCharts)
    await flush()

    expect(state.overview.value).toEqual(latestOverview)
    expect(state.charts.value).toEqual(latestCharts)
    expect(state.loading.value).toBe(false)

    firstOverview.reject(new Error('过期统计错误'))
    firstCharts.resolve(makeCharts('过期楼栋'))
    await flush()
    expect(state.overview.value).toEqual(latestOverview)
    expect(state.charts.value).toEqual(latestCharts)
    expect(state.errorText.value).toBe('')
    expect(state.loading.value).toBe(false)
  })

  it('状态筛选重取任务时只接受最后一次响应及其床位标签', async () => {
    const { state } = mountDashboard()
    await flush()
    const first = deferred<PageResult<TaskView>>()
    const second = deferred<PageResult<TaskView>>()
    mocks.list.mockReturnValueOnce(first.promise).mockReturnValueOnce(second.promise)

    state.taskStatusFilter.value = 'PENDING'
    await nextTick()
    state.taskStatusFilter.value = 'IN_PROGRESS'
    await nextTick()
    expect(mocks.list).toHaveBeenNthCalledWith(2, {
      date: todayIso(),
      status: 'PENDING',
      page: 1,
      size: 5
    })
    expect(mocks.list).toHaveBeenNthCalledWith(3, {
      date: todayIso(),
      status: 'IN_PROGRESS',
      page: 1,
      size: 5
    })

    const latestTask = makeTask(2, { residentId: 202, status: 'IN_PROGRESS' })
    second.resolve(page([latestTask]))
    await flush()
    expect(state.tasks.value).toEqual([latestTask])
    expect(state.bedLabels.value).toEqual({ 202: '未入住' })

    first.resolve(page([makeTask(1, { residentId: 101 })]))
    await flush()
    expect(state.tasks.value).toEqual([latestTask])
    expect(state.bedLabels.value).toEqual({ 202: '未入住' })
    expect(state.tasksLoading.value).toBe(false)
    expect(state.tasksError.value).toBe('')
    expect(mocks.currentAdmission).not.toHaveBeenCalledWith(101)
  })

  it('新任务已加载后忽略上一批仍在读取的床位标签', async () => {
    const { state } = mountDashboard()
    await flush()
    const oldTask = makeTask(1, { residentId: 101 })
    const latestTask = makeTask(2, { residentId: 202, status: 'COMPLETED' })
    const oldAdmission = deferred<{ bedLabel: string }>()
    mocks.list.mockReturnValueOnce(Promise.resolve(page([oldTask])))
    mocks.currentAdmission.mockReturnValueOnce(oldAdmission.promise)

    state.taskStatusFilter.value = 'PENDING'
    await flush()
    expect(state.tasks.value).toEqual([oldTask])

    mocks.list.mockReturnValueOnce(Promise.resolve(page([latestTask])))
    mocks.currentAdmission.mockResolvedValueOnce({ bedLabel: 'B-202' })
    state.taskStatusFilter.value = 'COMPLETED'
    await flush()
    expect(state.bedLabels.value).toEqual({ 202: 'B-202' })

    oldAdmission.resolve({ bedLabel: 'A-101' })
    await flush()
    expect(state.bedLabels.value).toEqual({ 202: 'B-202' })
  })

  it('visibleTasks 与展示组件共用同一个纯搜索函数', async () => {
    const { state } = mountDashboard()
    await flush()
    const tasks = [
      makeTask(1, { residentName: '王爷爷', careItemName: '晨间护理' }),
      makeTask(2, { residentName: '李奶奶', careItemName: '午间巡护' })
    ]
    state.tasks.value = tasks
    state.taskSearch.value = '  李奶奶 午间巡护 '

    expect(state.visibleTasks.value).toEqual(filterTodayTasks(tasks, state.taskSearch.value))
    expect(state.visibleTasks.value).toEqual([tasks[1]])
    state.taskSearch.value = ' '
    expect(state.visibleTasks.value).toBe(state.tasks.value)
  })

  it('关闭详情后丢弃迟到的成功或失败响应', async () => {
    const { state } = mountDashboard()
    await flush()
    const pending = deferred<TaskDetail>()
    mocks.detail.mockReturnValueOnce(pending.promise)

    const request = state.openDetail(makeTask(1))
    expect(state.detailVisible.value).toBe(true)
    expect(state.detailLoading.value).toBe(true)
    state.closeDetail()
    pending.reject(new Error('已关闭详情的迟到错误'))
    await request
    await flush()

    expect(state.detailVisible.value).toBe(false)
    expect(state.detailLoading.value).toBe(false)
    expect(state.selectedDetail.value).toBeNull()
    expect(state.detailError.value).toBe('')

    const lateSuccess = deferred<TaskDetail>()
    mocks.detail.mockReturnValueOnce(lateSuccess.promise)
    const successRequest = state.openDetail(makeTask(2))
    state.closeDetail()
    lateSuccess.resolve(makeDetail(makeTask(2)))
    await successRequest
    await flush()
    expect(state.detailVisible.value).toBe(false)
    expect(state.detailLoading.value).toBe(false)
    expect(state.selectedDetail.value).toBeNull()
    expect(state.detailError.value).toBe('')
  })

  it('连续打开详情时只保留最后一次响应', async () => {
    const { state } = mountDashboard()
    await flush()
    const first = deferred<TaskDetail>()
    const second = deferred<TaskDetail>()
    mocks.detail.mockReturnValueOnce(first.promise).mockReturnValueOnce(second.promise)
    const firstTask = makeTask(1)
    const secondTask = makeTask(2)

    void state.openDetail(firstTask)
    void state.openDetail(secondTask)
    second.resolve(makeDetail(secondTask))
    await flush()
    expect(state.selectedDetail.value?.task.id).toBe(2)

    first.resolve(makeDetail(firstTask))
    await flush()
    expect(state.selectedDetail.value?.task.id).toBe(2)
    expect(state.detailLoading.value).toBe(false)
  })

  it('登录用户 ID 变化时重新加载，同 ID 的资料更新不重复请求', async () => {
    const { auth } = mountDashboard()
    await flush()
    expect(mocks.overview).toHaveBeenCalledTimes(1)
    expect(mocks.charts).toHaveBeenCalledTimes(1)
    expect(mocks.list).toHaveBeenCalledTimes(1)

    auth.me = { ...auth.me!, id: 2 }
    await flush()
    expect(mocks.overview).toHaveBeenCalledTimes(2)
    expect(mocks.charts).toHaveBeenCalledTimes(2)
    expect(mocks.list).toHaveBeenCalledTimes(2)

    auth.me = { ...auth.me!, displayName: '同用户新名称' }
    await flush()
    expect(mocks.overview).toHaveBeenCalledTimes(2)
    expect(mocks.charts).toHaveBeenCalledTimes(2)
    expect(mocks.list).toHaveBeenCalledTimes(2)
  })

  it('scope 销毁后使统计、任务、床位标签和详情的迟到响应失效', async () => {
    const summary = deferred<Overview>()
    const trends = deferred<Charts>()
    const taskList = deferred<PageResult<TaskView>>()
    const detail = deferred<TaskDetail>()
    mocks.overview.mockReturnValueOnce(summary.promise)
    mocks.charts.mockReturnValueOnce(trends.promise)
    mocks.list.mockReturnValueOnce(taskList.promise)
    mocks.detail.mockReturnValueOnce(detail.promise)
    const { state, unmount } = mountDashboard()
    const detailRequest = state.openDetail(makeTask(9))

    unmount()
    summary.resolve(makeOverview({ totalResidents: 100 }))
    trends.resolve(makeCharts())
    taskList.resolve(page([makeTask(1)]))
    detail.resolve(makeDetail(makeTask(9)))
    await detailRequest
    await flush()

    expect(state.overview.value).toBeNull()
    expect(state.charts.value).toBeNull()
    expect(state.tasks.value).toEqual([])
    expect(state.selectedDetail.value).toBeNull()
    expect(state.errorText.value).toBe('')
    expect(state.tasksError.value).toBe('')
    expect(state.detailError.value).toBe('')
    expect(mocks.currentAdmission).not.toHaveBeenCalled()
  })
})
