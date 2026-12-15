import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, defineComponent, h, nextTick, ref, type App } from 'vue'
import { createPinia } from 'pinia'
import { useAuthStore, type Me } from '@/stores/auth'
import type { Admission, Caregiver, Resident } from '@/shared/api/residents'
import type { PageResult } from '@/shared/types'
import { useResidentList } from '@/features/residents/composables/useResidentList'
import {
  buildResidentPayload,
  createResidentFormState,
  useResidentForm,
  validateResidentForm
} from '@/features/residents/composables/useResidentForm'
import { useResidentDetail } from '@/features/residents/composables/useResidentDetail'

const mocks = vi.hoisted(() => ({
  list: vi.fn(),
  get: vi.fn(),
  create: vi.fn(),
  update: vi.fn(),
  assign: vi.fn(),
  unassign: vi.fn(),
  caregivers: vi.fn(),
  admissionHistory: vi.fn()
}))

vi.mock('@/shared/api/residents', () => ({
  residentsApi: {
    list: mocks.list,
    get: mocks.get,
    create: mocks.create,
    update: mocks.update,
    assign: mocks.assign,
    unassign: mocks.unassign,
    caregivers: mocks.caregivers,
    admissionHistory: mocks.admissionHistory
  }
}))

function makeResident(id = 1, overrides: Partial<Resident> = {}): Resident {
  return {
    id,
    residentNo: `R-${String(id).padStart(3, '0')}`,
    name: `老人 ${id}`,
    gender: 'FEMALE',
    birthDate: '1940-01-02',
    idCardMasked: '110***********1234',
    phone: '13800000000',
    contactName: '联系人',
    contactPhone: '13900000000',
    contactRelation: '子女',
    careLevel: 'MEDIUM',
    healthNotes: '高血压',
    allergyNotes: '青霉素',
    status: 'ACTIVE',
    version: 3,
    caregivers: [],
    ...overrides
  }
}

function makeAdmission(id = 1, residentId = 1, overrides: Partial<Admission> = {}): Admission {
  return {
    id,
    residentId,
    bedLabel: `A-${id}`,
    admitAt: '2026-01-02T08:30:00',
    status: 'ACTIVE',
    ...overrides
  }
}

function makeCaregiver(id = 7): Caregiver {
  return { id, displayName: `护理员 ${id}`, username: `caregiver${id}` }
}

function page(items: Resident[], currentPage = 1): PageResult<Resident> {
  return { items, page: currentPage, size: 20, total: items.length }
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

const mounted: Array<{ app: App; root: HTMLElement }> = []

function mountState<T>(
  callback: () => T,
  {
    permissions = ['resident:write', 'assignment:manage'],
    roles = ['SUPERVISOR']
  }: { permissions?: string[]; roles?: string[] } = {}
) {
  const pinia = createPinia()
  const auth = useAuthStore(pinia)
  auth.me = {
    id: 1,
    username: 'resident-test',
    displayName: '测试用户',
    roles,
    permissions
  } satisfies Me

  let state!: T
  const Host = defineComponent({
    setup() {
      state = callback()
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
  mocks.list.mockResolvedValue(page([]))
  mocks.get.mockImplementation(async (id: number) => makeResident(id))
  mocks.create.mockResolvedValue(makeResident())
  mocks.update.mockResolvedValue(makeResident())
  mocks.assign.mockResolvedValue(undefined)
  mocks.unassign.mockResolvedValue(undefined)
  mocks.caregivers.mockResolvedValue([makeCaregiver()])
  mocks.admissionHistory.mockResolvedValue([])
})

afterEach(() => {
  while (mounted.length) {
    const record = mounted.pop()!
    record.app.unmount()
    record.root.remove()
  }
})

describe('useResidentList', () => {
  it('按现有接口参数加载，筛选回第一页并支持分页', async () => {
    const { state } = mountState(useResidentList)
    await flush()
    expect(mocks.list).toHaveBeenNthCalledWith(1, { keyword: '', status: '', page: 1, size: 20 })

    state.query.keyword = '张'
    state.query.status = 'ACTIVE'
    state.query.page = 4
    await state.resetAndLoad()
    expect(mocks.list).toHaveBeenNthCalledWith(2, { keyword: '张', status: 'ACTIVE', page: 1, size: 20 })

    await state.changePage(2)
    expect(mocks.list).toHaveBeenNthCalledWith(3, { keyword: '张', status: 'ACTIVE', page: 2, size: 20 })
    await state.changePage(0.5)
    expect(state.query.page).toBe(1)
  })

  it('只接收最后一次列表请求，过期错误不清空新结果或新加载状态', async () => {
    const { state } = mountState(useResidentList)
    await flush()
    const first = deferred<PageResult<Resident>>()
    const second = deferred<PageResult<Resident>>()
    mocks.list.mockReturnValueOnce(first.promise).mockReturnValueOnce(second.promise)

    void state.load()
    void state.load()
    const latest = makeResident(2)
    second.resolve(page([latest]))
    await flush()
    expect(state.rows.value).toEqual([latest])
    expect(state.loading.value).toBe(false)

    first.reject(new Error('过期列表错误'))
    await flush()
    expect(state.rows.value).toEqual([latest])
    expect(state.errorText.value).toBe('')
    expect(state.loading.value).toBe(false)
  })

  it('当前请求失败时保留可重试错误，卸载后忽略迟到响应', async () => {
    const { state } = mountState(useResidentList)
    await flush()
    mocks.list.mockRejectedValueOnce(new Error('网络不可用'))
    await state.load()
    expect(state.errorText.value).toBe('网络不可用')

    const pending = deferred<PageResult<Resident>>()
    const mountedState = mountState(useResidentList)
    mocks.list.mockReturnValueOnce(pending.promise)
    const request = mountedState.state.load()
    mountedState.unmount()
    pending.resolve(page([makeResident(9)]))
    await request
    expect(mountedState.state.rows.value).toEqual([])
    expect(mountedState.state.errorText.value).toBe('')
  })

  it('无写入和分配权限时不能打开表单或调用取消分配接口', async () => {
    const { state } = mountState(useResidentList, { permissions: [], roles: ['CAREGIVER'] })
    await flush()
    const resident = makeResident()

    state.openCreate()
    state.openEdit(resident)
    expect(state.formOpen.value).toBe(false)
    expect(state.editing.value).toBeNull()
    expect(await state.removeAssignment(resident, 7)).toBe(false)
    expect(mocks.unassign).not.toHaveBeenCalled()
    expect(state.canWrite.value).toBe(false)
    expect(state.canManageAssignments.value).toBe(false)
  })

  it('授权用户可打开对应表单，取消分配成功后刷新并处理失败', async () => {
    const { state } = mountState(useResidentList)
    await flush()
    const resident = makeResident()
    state.openCreate()
    expect(state.formOpen.value).toBe(true)
    expect(state.editing.value).toBeNull()
    state.formOpen.value = false
    state.openEdit(resident)
    expect(state.formOpen.value).toBe(true)
    expect(state.editing.value).toEqual(resident)

    expect(await state.removeAssignment(resident, 7)).toBe(true)
    expect(mocks.unassign).toHaveBeenCalledWith(1, 7)
    await flush()
    expect(mocks.list).toHaveBeenCalledTimes(2)
    expect(state.assignmentBusy.value).toBe('')

    mocks.list.mockClear()
    mocks.unassign.mockRejectedValueOnce(new Error('版本冲突'))
    expect(await state.removeAssignment(resident, 7)).toBe(false)
    expect(state.assignmentError.value).toBe('版本冲突')
    expect(mocks.list).not.toHaveBeenCalled()
  })

  it('保存事件关闭表单并重取当前列表', async () => {
    const { state } = mountState(useResidentList)
    await flush()
    state.openCreate()
    await state.saved()
    expect(state.formOpen.value).toBe(false)
    expect(mocks.list).toHaveBeenCalledTimes(2)
  })
})

describe('resident form behavior', () => {
  it('编辑初始化不回显原证件号，校验必填项并保留可选字段语义', () => {
    const resident = makeResident()
    const form = createResidentFormState(resident)
    expect(form.name).toBe(resident.name)
    expect(form.idCard).toBe('')
    expect(form.idCard).not.toContain('1234')

    form.name = '   '
    expect(validateResidentForm(form)).toEqual({ name: '请输入姓名', gender: '' })
    form.name = '王奶奶'
    form.birthDate = ''
    form.phone = ''
    form.careLevel = ''
    const payload = buildResidentPayload(form, resident)
    expect(payload).toMatchObject({ name: '王奶奶', gender: 'FEMALE', version: 3 })
    expect(payload).not.toHaveProperty('idCard')
    expect(payload).toHaveProperty('birthDate', undefined)
    expect(payload).toHaveProperty('phone', undefined)
    expect(payload).toHaveProperty('careLevel', undefined)

    form.idCard = '110101194001021234'
    expect(buildResidentPayload(form, resident).idCard).toBe('110101194001021234')
    expect(buildResidentPayload(form, null)).not.toHaveProperty('version')
  })

  it('打开时重置表单，创建成功后返回结果，必填校验不发送请求', async () => {
    const open = ref(false)
    const resident = ref<Resident | null>(null)
    const { state } = mountState(() => useResidentForm(open, resident))
    state.form.name = '不应保留'
    open.value = true
    await nextTick()
    expect(state.form.name).toBe('')

    expect(await state.submit()).toBeNull()
    expect(state.fieldErrors.name).toBe('请输入姓名')
    expect(mocks.create).not.toHaveBeenCalled()

    state.form.name = '新老人'
    state.form.idCard = '110101194001021234'
    expect(await state.submit()).toBe('created')
    expect(mocks.create).toHaveBeenCalledWith(
      expect.objectContaining({ name: '新老人', gender: 'FEMALE', idCard: '110101194001021234' })
    )
    expect(mocks.update).not.toHaveBeenCalled()
  })

  it('编辑提交携带当前版本，空证件号不会覆盖，接口错误留在表单内', async () => {
    const open = ref(true)
    const resident = ref<Resident | null>(makeResident(4, { version: 8 }))
    const { state } = mountState(() => useResidentForm(open, resident))
    state.form.idCard = ''
    mocks.update.mockRejectedValueOnce(new Error('档案已被他人修改'))

    expect(await state.submit()).toBeNull()
    expect(mocks.update).toHaveBeenCalledWith(4, expect.objectContaining({ version: 8 }))
    expect(mocks.update.mock.calls[0][1]).not.toHaveProperty('idCard')
    expect(state.errorText.value).toBe('档案已被他人修改')
    expect(open.value).toBe(true)

    mocks.update.mockResolvedValueOnce(makeResident(4, { version: 9 }))
    expect(await state.submit()).toBe('updated')
    expect(state.errorText.value).toBe('')
  })

  it('无 resident:write 时直接提交也被拦截', async () => {
    const open = ref(true)
    const resident = ref<Resident | null>(null)
    const { state } = mountState(() => useResidentForm(open, resident), {
      permissions: [],
      roles: ['CAREGIVER']
    })
    state.form.name = '越权写入'
    expect(await state.submit()).toBeNull()
    expect(state.errorText.value).toBe('没有维护老人档案的权限')
    expect(mocks.create).not.toHaveBeenCalled()
    expect(mocks.update).not.toHaveBeenCalled()
  })

  it('防止重复提交，关闭和卸载使迟到的保存结果失效', async () => {
    const open = ref(true)
    const resident = ref<Resident | null>(null)
    const pending = deferred<Resident>()
    mocks.create.mockReturnValueOnce(pending.promise)
    const { state } = mountState(() => useResidentForm(open, resident))
    state.form.name = '新老人'

    const request = state.submit()
    expect(await state.submit()).toBeNull()
    expect(mocks.create).toHaveBeenCalledTimes(1)
    state.cancel()
    open.value = false
    await nextTick()
    pending.resolve(makeResident())
    expect(await request).toBeNull()
    expect(state.saving.value).toBe(false)
    expect(state.errorText.value).toBe('')

    const secondOpen = ref(true)
    const secondResident = ref<Resident | null>(null)
    const secondPending = deferred<Resident>()
    mocks.create.mockReturnValueOnce(secondPending.promise)
    const second = mountState(() => useResidentForm(secondOpen, secondResident))
    second.state.form.name = '卸载中的老人'
    const secondRequest = second.state.submit()
    second.unmount()
    secondPending.resolve(makeResident(2))
    expect(await secondRequest).toBeNull()
  })
})

describe('useResidentDetail', () => {
  it('加载详情后独立读取入住历史，仅授权时读取护理员选项', async () => {
    const id = ref(1)
    mocks.admissionHistory.mockResolvedValueOnce([
      makeAdmission(1, 1, { status: 'DISCHARGED', dischargeAt: '2026-02-01T09:00:00' }),
      makeAdmission(2, 1, { status: 'ACTIVE', bedLabel: 'B-201' })
    ])
    const { state } = mountState(() => useResidentDetail(id))
    await flush()

    expect(mocks.get).toHaveBeenCalledWith(1)
    expect(mocks.admissionHistory).toHaveBeenCalledWith(1)
    expect(mocks.caregivers).toHaveBeenCalledTimes(1)
    expect(state.resident.value?.id).toBe(1)
    expect(state.currentAdmission.value?.id).toBe(2)
    expect(state.currentAdmission.value?.bedLabel).toBe('B-201')
    expect(state.caregivers.value).toEqual([makeCaregiver()])
    expect(state.loading.value).toBe(false)
    expect(state.admissionsLoading.value).toBe(false)
  })

  it('护理员只读视图不请求护理员选项，也不能打开或提交分配', async () => {
    const id = ref(1)
    const { state } = mountState(() => useResidentDetail(id), { permissions: [], roles: ['CAREGIVER'] })
    await flush()

    expect(mocks.admissionHistory).toHaveBeenCalledWith(1)
    expect(mocks.caregivers).not.toHaveBeenCalled()
    expect(state.caregivers.value).toEqual([])
    state.selectedCaregiver.value = 7
    state.openAssign()
    expect(state.assignVisible.value).toBe(false)
    expect(await state.assignCaregiver()).toBe(false)
    expect(mocks.assign).not.toHaveBeenCalled()
  })

  it('入住历史失败不影响详情，可单独重试且不会重取详情', async () => {
    const id = ref(1)
    mocks.admissionHistory.mockRejectedValueOnce(new Error('入住服务暂不可用'))
    const { state } = mountState(() => useResidentDetail(id))
    await flush()

    expect(state.resident.value).not.toBeNull()
    expect(state.errorText.value).toBe('')
    expect(state.admissionsError.value).toBe('入住服务暂不可用')
    expect(state.admissionsLoaded.value).toBe(false)
    expect(state.currentAdmission.value).toBeNull()

    mocks.admissionHistory.mockResolvedValueOnce([makeAdmission(3)])
    mocks.get.mockClear()
    await state.loadAdmissions()
    expect(state.admissionsError.value).toBe('')
    expect(state.admissionsLoaded.value).toBe(true)
    expect(state.currentAdmission.value?.id).toBe(3)
    expect(mocks.get).not.toHaveBeenCalled()
  })

  it('详情失败不会继续请求入住或护理员，重试可恢复', async () => {
    const id = ref(1)
    mocks.get.mockRejectedValueOnce(new Error('无权查看'))
    const { state } = mountState(() => useResidentDetail(id))
    await flush()
    expect(state.errorText.value).toBe('无权查看')
    expect(state.resident.value).toBeNull()
    expect(mocks.admissionHistory).not.toHaveBeenCalled()
    expect(mocks.caregivers).not.toHaveBeenCalled()

    await state.load()
    await flush()
    expect(state.errorText.value).toBe('')
    expect(state.resident.value?.id).toBe(1)
    expect(mocks.admissionHistory).toHaveBeenCalledTimes(1)
  })

  it('路由档案切换只接受最新详情，并清理前一人的入住和分配信息', async () => {
    const id = ref(1)
    const first = deferred<Resident>()
    const second = deferred<Resident>()
    mocks.get.mockReturnValueOnce(first.promise).mockReturnValueOnce(second.promise)
    const { state } = mountState(() => useResidentDetail(id))
    state.assignVisible.value = true
    state.admissions.value = [makeAdmission(1, 1)]

    id.value = 2
    await nextTick()
    expect(state.resident.value).toBeNull()
    expect(state.admissions.value).toEqual([])
    expect(state.assignVisible.value).toBe(false)
    second.resolve(makeResident(2))
    await flush()
    expect(state.resident.value?.id).toBe(2)

    first.resolve(makeResident(1))
    await flush()
    expect(state.resident.value?.id).toBe(2)
    expect(mocks.admissionHistory).toHaveBeenCalledTimes(1)
    expect(mocks.admissionHistory).toHaveBeenCalledWith(2)
    expect(mocks.admissionHistory).not.toHaveBeenCalledWith(1)
  })

  it('入住历史快速重试只接收最后一次成功或错误', async () => {
    const id = ref(1)
    const { state } = mountState(() => useResidentDetail(id))
    await flush()
    const first = deferred<Admission[]>()
    const second = deferred<Admission[]>()
    mocks.admissionHistory.mockReturnValueOnce(first.promise).mockReturnValueOnce(second.promise)

    void state.loadAdmissions()
    void state.loadAdmissions()
    second.resolve([makeAdmission(8)])
    await flush()
    expect(state.admissions.value.map((item) => item.id)).toEqual([8])
    expect(state.admissionsLoading.value).toBe(false)

    first.reject(new Error('过期入住错误'))
    await flush()
    expect(state.admissions.value.map((item) => item.id)).toEqual([8])
    expect(state.admissionsError.value).toBe('')
    expect(state.admissionsLoaded.value).toBe(true)
  })

  it('护理员选项迟到响应受路由和权限变化约束', async () => {
    const id = ref(1)
    const options = deferred<Caregiver[]>()
    mocks.caregivers.mockReturnValueOnce(options.promise)
    const { state, auth } = mountState(() => useResidentDetail(id))
    await flush()
    expect(mocks.caregivers).toHaveBeenCalledTimes(1)

    auth.me = { ...auth.me!, permissions: [] }
    await nextTick()
    options.resolve([makeCaregiver(99)])
    await flush()
    expect(state.caregivers.value).toEqual([])
    expect(state.caregiversLoading.value).toBe(false)

    id.value = 2
    await flush()
    expect(mocks.caregivers).toHaveBeenCalledTimes(1)
  })

  it('分配使用原接口参数，成功关闭并刷新，失败保留弹窗与错误', async () => {
    const id = ref(1)
    const { state } = mountState(() => useResidentDetail(id))
    await flush()
    state.openAssign()
    state.selectedCaregiver.value = 7
    expect(await state.assignCaregiver()).toBe(true)
    expect(mocks.assign).toHaveBeenCalledWith(1, 7)
    expect(state.assignVisible.value).toBe(false)
    expect(state.selectedCaregiver.value).toBeNull()
    await flush()
    expect(mocks.get).toHaveBeenCalledTimes(2)

    state.openAssign()
    state.selectedCaregiver.value = 8
    mocks.assign.mockRejectedValueOnce(new Error('护理员不可分配'))
    expect(await state.assignCaregiver()).toBe(false)
    expect(state.assignVisible.value).toBe(true)
    expect(state.assignmentError.value).toBe('护理员不可分配')
  })

  it('未选择护理员和重复提交不调用接口，关闭后忽略迟到成功', async () => {
    const id = ref(1)
    const { state } = mountState(() => useResidentDetail(id))
    await flush()
    state.openAssign()
    expect(await state.assignCaregiver()).toBe(false)
    expect(mocks.assign).not.toHaveBeenCalled()

    const pending = deferred<void>()
    mocks.assign.mockReturnValueOnce(pending.promise)
    state.selectedCaregiver.value = 7
    const request = state.assignCaregiver()
    expect(await state.assignCaregiver()).toBe(false)
    expect(mocks.assign).toHaveBeenCalledTimes(1)
    state.closeAssign()
    pending.resolve()
    expect(await request).toBe(false)
    expect(state.assignVisible.value).toBe(false)
    expect(state.assigning.value).toBe(false)
    expect(mocks.get).toHaveBeenCalledTimes(1)
  })

  it('卸载后使详情、入住历史、护理员选项和分配响应全部失效', async () => {
    const id = ref(1)
    const detail = deferred<Resident>()
    mocks.get.mockReturnValueOnce(detail.promise)
    const { state, unmount } = mountState(() => useResidentDetail(id))
    unmount()
    detail.resolve(makeResident())
    await flush()

    expect(state.resident.value).toBeNull()
    expect(state.admissions.value).toEqual([])
    expect(state.caregivers.value).toEqual([])
    expect(state.errorText.value).toBe('')
    expect(mocks.admissionHistory).not.toHaveBeenCalled()
    expect(mocks.caregivers).not.toHaveBeenCalled()

    const secondId = ref(2)
    const history = deferred<Admission[]>()
    const options = deferred<Caregiver[]>()
    mocks.admissionHistory.mockReturnValueOnce(history.promise)
    mocks.caregivers.mockReturnValueOnce(options.promise)
    const second = mountState(() => useResidentDetail(secondId))
    await flush()
    second.unmount()
    history.resolve([makeAdmission(1, 2)])
    options.resolve([makeCaregiver(10)])
    await flush()
    expect(second.state.admissions.value).toEqual([])
    expect(second.state.caregivers.value).toEqual([])
    expect(second.state.admissionsError.value).toBe('')
  })
})
