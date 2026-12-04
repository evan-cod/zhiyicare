import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, defineComponent, h, nextTick, type App } from 'vue'
import { createPinia } from 'pinia'
import { useAuthStore, type Me } from '@/stores/auth'
import type { Admission, Resident } from '@/shared/api/residents'
import type { Bed, Building, StructureBuilding } from '@/features/beds/api/beds'
import {
  bedLabel,
  bedTone,
  summarizeBuilding,
  summarizeStructure,
  useBedLayout
} from '@/features/beds/composables/useBedLayout'

const mocks = vi.hoisted(() => ({
  layout: vi.fn(),
  structure: vi.fn(),
  available: vi.fn(),
  createBuilding: vi.fn(),
  createFloor: vi.fn(),
  createRoom: vi.fn(),
  createBed: vi.fn(),
  setBedStatus: vi.fn(),
  admit: vi.fn(),
  transfer: vi.fn(),
  discharge: vi.fn(),
  residents: vi.fn(),
  currentAdmission: vi.fn()
}))

vi.mock('@/features/beds/api/beds', () => ({
  bedsApi: {
    layout: mocks.layout,
    structure: mocks.structure,
    available: mocks.available,
    createBuilding: mocks.createBuilding,
    createFloor: mocks.createFloor,
    createRoom: mocks.createRoom,
    createBed: mocks.createBed,
    setBedStatus: mocks.setBedStatus,
    admit: mocks.admit,
    transfer: mocks.transfer,
    discharge: mocks.discharge
  }
}))
vi.mock('@/shared/api/residents', () => ({
  residentsApi: { list: mocks.residents, currentAdmission: mocks.currentAdmission }
}))

function makeBed(id: number, overrides: Partial<Bed> = {}): Bed {
  return { id, bedNo: `${id}`.padStart(2, '0'), status: 'ENABLED', occupancy: null, ...overrides }
}

function makeLayout(name = 'A栋'): Building[] {
  return [
    {
      buildingId: 1,
      buildingName: name,
      floors: [
        {
          id: 11,
          name: '一层',
          floorNo: 1,
          rooms: [
            {
              id: 111,
              name: '101室',
              roomNo: '101',
              roomType: 'MULTI',
              beds: [
                makeBed(1),
                makeBed(2, {
                  occupancy: { residentId: 91, residentName: '张奶奶', residentNo: 'R001' }
                }),
                makeBed(3, {
                  occupancy: { residentId: null, residentName: null, residentNo: null }
                }),
                makeBed(4, {
                  status: 'DISABLED',
                  occupancy: { residentId: 92, residentName: '不应显示', residentNo: 'R002' }
                })
              ]
            }
          ]
        }
      ]
    }
  ]
}

function makeStructure(): StructureBuilding[] {
  return [
    {
      buildingId: 1,
      buildingName: 'A栋',
      floors: [
        {
          id: 11,
          name: '一层',
          floorNo: 1,
          rooms: [
            {
              id: 111,
              name: '101室',
              roomNo: '101',
              roomType: 'MULTI',
              beds: [
                { id: 1, bedNo: '01', status: 'ENABLED' },
                { id: 4, bedNo: '04', status: 'DISABLED' }
              ]
            }
          ]
        }
      ]
    }
  ]
}

function makeResident(id = 91): Resident {
  return {
    id,
    residentNo: `R${id}`,
    name: '张奶奶',
    gender: 'FEMALE',
    status: 'ACTIVE',
    caregivers: []
  }
}

function makeAdmission(id = 501): Admission {
  return {
    id,
    residentId: 91,
    residentName: '张奶奶',
    bedId: 2,
    bedLabel: 'A栋-101-02',
    admitAt: '2026-12-01T08:00:00',
    status: 'ACTIVE'
  }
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

type BedsState = ReturnType<typeof useBedLayout>
const mounted: Array<{ app: App; root: HTMLElement }> = []

function mountBeds({
  permissions = ['facility:read', 'facility:manage', 'admission:read', 'admission:manage'],
  roles = ['SUPERVISOR']
}: { permissions?: string[]; roles?: string[] } = {}) {
  const pinia = createPinia()
  const auth = useAuthStore(pinia)
  auth.me = {
    id: 1,
    username: 'beds-test',
    displayName: '测试用户',
    roles,
    permissions
  } satisfies Me
  const notify = vi.fn()
  let state!: BedsState
  const Host = defineComponent({
    setup() {
      state = useBedLayout({ notify })
      return () => h('div')
    }
  })
  const root = document.createElement('div')
  document.body.append(root)
  const app = createApp(Host)
  app.use(pinia)
  app.mount(root)
  mounted.push({ app, root })
  return { state, auth, notify }
}

beforeEach(() => {
  vi.resetAllMocks()
  mocks.layout.mockImplementation(async () => makeLayout())
  mocks.structure.mockImplementation(async () => makeStructure())
  mocks.available.mockResolvedValue({ items: [{ id: 8, label: 'B栋-201-01' }] })
  mocks.residents.mockResolvedValue({ items: [makeResident()], page: 1, size: 100, total: 1 })
  mocks.currentAdmission.mockResolvedValue(makeAdmission())
  mocks.createBuilding.mockResolvedValue({ id: 1 })
  mocks.createFloor.mockResolvedValue({ id: 11 })
  mocks.createRoom.mockResolvedValue({ id: 111 })
  mocks.createBed.mockResolvedValue({ id: 1 })
  mocks.setBedStatus.mockResolvedValue(undefined)
  mocks.admit.mockResolvedValue({ id: 501 })
  mocks.transfer.mockResolvedValue(undefined)
  mocks.discharge.mockResolvedValue(undefined)
})

afterEach(() => {
  vi.restoreAllMocks()
  while (mounted.length) {
    const record = mounted.pop()!
    record.app.unmount()
    record.root.remove()
  }
})

describe('床位状态与统计', () => {
  it('停用优先于占用，受限占用计入已占用但不泄露身份', () => {
    const building = makeLayout()[0]
    const beds = building.floors[0].rooms[0].beds
    expect(bedTone(beds[3])).toBe('disabled')
    expect(bedTone(beds[2])).toBe('opaque')
    expect(bedLabel(beds[2])).toBe('信息受限')
    expect(bedLabel(beds[2])).not.toContain('张奶奶')
    expect(summarizeBuilding(building)).toEqual({ total: 4, free: 1, occupied: 2, disabled: 1 })
    expect(summarizeBuilding(null)).toEqual({ total: 0, free: 0, occupied: 0, disabled: 0 })
  })

  it('纯结构统计只依据设施状态', () => {
    expect(summarizeStructure(makeStructure()[0])).toEqual({ total: 2, enabled: 1, disabled: 1 })
  })
})

describe('useBedLayout 数据与权限', () => {
  it('facility:read 优先读取入住布局并计算当前楼栋占用率', async () => {
    const { state } = mountBeds()
    await flush()
    expect(mocks.layout).toHaveBeenCalledTimes(1)
    expect(mocks.structure).not.toHaveBeenCalled()
    expect(state.activeBuildingId.value).toBe(1)
    expect(state.occupancySummary.value).toEqual({ total: 4, free: 1, occupied: 2, disabled: 1 })
    expect(state.usagePct.value).toBe(50)
  })

  it('只有 facility:manage 时只读取纯结构，不回退到布局', async () => {
    const { state } = mountBeds({ permissions: ['facility:manage'], roles: ['ADMIN'] })
    await flush()
    expect(mocks.structure).toHaveBeenCalledTimes(1)
    expect(mocks.layout).not.toHaveBeenCalled()
    expect(state.buildings.value).toEqual([])
    expect(state.currentStructureBuilding.value?.buildingName).toBe('A栋')
  })

  it('没有任何床位权限时不发请求并显示权限说明', async () => {
    const { state } = mountBeds({ permissions: [], roles: [] })
    await flush()
    expect(mocks.layout).not.toHaveBeenCalled()
    expect(mocks.structure).not.toHaveBeenCalled()
    expect(state.loadError.value).toContain('没有床位')
    expect(state.loading.value).toBe(false)
  })

  it('只接受最后一次布局刷新的响应，过期结果不能覆盖新数据', async () => {
    const first = deferred<Building[]>()
    const second = deferred<Building[]>()
    mocks.layout.mockReset()
    mocks.layout.mockImplementationOnce(() => first.promise).mockImplementationOnce(() => second.promise)
    const { state } = mountBeds()
    const reload = state.load()
    second.resolve(makeLayout('新楼栋'))
    await reload
    first.resolve(makeLayout('旧楼栋'))
    await flush()
    expect(state.currentBuilding.value?.buildingName).toBe('新楼栋')
    expect(state.loading.value).toBe(false)
  })
})

describe('入住与受限床位', () => {
  it('受限占用只提示权限，不查询老人或当前入住记录', async () => {
    const { state, notify } = mountBeds({ permissions: ['facility:read'], roles: ['CAREGIVER'] })
    await flush()
    const opaque = state.buildings.value[0].floors[0].rooms[0].beds[2]
    await state.activateBed(opaque)
    expect(mocks.currentAdmission).not.toHaveBeenCalled()
    expect(mocks.residents).not.toHaveBeenCalled()
    expect(state.detailDialogOpen.value).toBe(false)
    expect(notify).toHaveBeenCalledWith('info', expect.stringContaining('不在你的负责范围内'))
  })

  it('无入住管理权限时空床不打开登记弹窗', async () => {
    const { state, notify } = mountBeds({ permissions: ['facility:read'], roles: ['CAREGIVER'] })
    await flush()
    await state.openAdmit(state.buildings.value[0].floors[0].rooms[0].beds[0])
    expect(state.admitDialogOpen.value).toBe(false)
    expect(mocks.residents).not.toHaveBeenCalled()
    expect(notify).toHaveBeenCalledWith('info', '办理入住需要入住管理权限')
  })

  it('关闭入住弹窗会作废尚未返回的老人列表，不产生取消错误', async () => {
    const pending = deferred<{ items: Resident[] }>()
    mocks.residents.mockReturnValue(pending.promise)
    const { state } = mountBeds()
    await flush()
    const opening = state.openAdmit(state.buildings.value[0].floors[0].rooms[0].beds[0])
    state.closeAdmit()
    pending.resolve({ items: [makeResident()] })
    await opening
    await flush()
    expect(state.admitDialogOpen.value).toBe(false)
    expect(state.residentOptions.value).toEqual([])
    expect(state.admitError.value).toBe('')
    expect(state.residentsLoading.value).toBe(false)
  })

  it('入住使用精确参数、去除备注空白并阻止重复提交', async () => {
    const pending = deferred<{ id: number }>()
    mocks.admit.mockReturnValue(pending.promise)
    const { state, notify } = mountBeds()
    await flush()
    await state.openAdmit(state.buildings.value[0].floors[0].rooms[0].beds[0])
    state.selectedResidentId.value = 91
    state.admitNote.value = '  术后观察  '
    const submit = state.submitAdmit()
    await state.submitAdmit()
    expect(mocks.admit).toHaveBeenCalledTimes(1)
    expect(mocks.admit).toHaveBeenCalledWith(91, 1, '术后观察')
    pending.resolve({ id: 501 })
    await submit
    await flush()
    expect(state.admitDialogOpen.value).toBe(false)
    expect(notify).toHaveBeenCalledWith('success', '入住登记完成')
    expect(mocks.layout).toHaveBeenCalledTimes(2)
  })

  it('入住接口失败保留弹窗和已选值，并显示业务错误', async () => {
    mocks.admit.mockRejectedValue(new Error('老人已有在住记录'))
    const { state } = mountBeds()
    await flush()
    await state.openAdmit(state.buildings.value[0].floors[0].rooms[0].beds[0])
    state.selectedResidentId.value = 91
    await state.submitAdmit()
    expect(state.admitDialogOpen.value).toBe(true)
    expect(state.selectedResidentId.value).toBe(91)
    expect(state.admitError.value).toBe('老人已有在住记录')
    expect(state.admitPending.value).toBe(false)
  })
})

describe('转床与退住', () => {
  it('转床取消只是关闭弹窗，不发请求也不显示错误', async () => {
    const { state } = mountBeds()
    await flush()
    await state.openOccupied(state.buildings.value[0].floors[0].rooms[0].beds[1])
    await state.openTransfer()
    expect(mocks.available).toHaveBeenCalledTimes(1)
    state.closeTransfer()
    expect(mocks.transfer).not.toHaveBeenCalled()
    expect(state.transferDialogOpen.value).toBe(false)
    expect(state.transferError.value).toBe('')
    expect(state.transferTarget.value).toBeNull()
  })

  it('转床使用当前在住记录、目标床位和 trim 后原因', async () => {
    const { state, notify } = mountBeds()
    await flush()
    await state.openOccupied(state.buildings.value[0].floors[0].rooms[0].beds[1])
    await state.openTransfer()
    state.selectedTransferBedId.value = 8
    state.transferReason.value = '  照护需要  '
    await state.submitTransfer()
    expect(mocks.transfer).toHaveBeenCalledWith(501, 8, '照护需要')
    expect(state.transferDialogOpen.value).toBe(false)
    expect(notify).toHaveBeenCalledWith('success', '转床完成')
  })

  it('转床失败保留弹窗与目标床位，错误不会被当作取消吞掉', async () => {
    mocks.transfer.mockRejectedValue(new Error('目标床位已被占用'))
    const { state } = mountBeds()
    await flush()
    await state.openOccupied(state.buildings.value[0].floors[0].rooms[0].beds[1])
    await state.openTransfer()
    state.selectedTransferBedId.value = 8
    await state.submitTransfer()
    expect(state.transferDialogOpen.value).toBe(true)
    expect(state.selectedTransferBedId.value).toBe(8)
    expect(state.transferError.value).toBe('目标床位已被占用')
  })

  it('退住确认框取消时不调接口、不关详情、不提示错误', async () => {
    vi.spyOn(window, 'confirm').mockReturnValue(false)
    const { state, notify } = mountBeds()
    await flush()
    await state.openOccupied(state.buildings.value[0].floors[0].rooms[0].beds[1])
    await state.discharge()
    expect(window.confirm).toHaveBeenCalledTimes(1)
    expect(mocks.discharge).not.toHaveBeenCalled()
    expect(state.detailDialogOpen.value).toBe(true)
    expect(state.admissionActionError.value).toBe('')
    expect(notify).not.toHaveBeenCalled()
  })

  it('确认退住使用现有备注契约并刷新布局', async () => {
    vi.spyOn(window, 'confirm').mockReturnValue(true)
    const { state, notify } = mountBeds()
    await flush()
    await state.openOccupied(state.buildings.value[0].floors[0].rooms[0].beds[1])
    await state.discharge()
    expect(mocks.discharge).toHaveBeenCalledWith(501, '床位管理页操作')
    expect(state.detailDialogOpen.value).toBe(false)
    expect(notify).toHaveBeenCalledWith('success', '已办理退住')
    expect(mocks.layout).toHaveBeenCalledTimes(2)
  })

  it('退住失败保留详情并显示错误', async () => {
    vi.spyOn(window, 'confirm').mockReturnValue(true)
    mocks.discharge.mockRejectedValue(new Error('仍有未完成任务'))
    const { state } = mountBeds()
    await flush()
    await state.openOccupied(state.buildings.value[0].floors[0].rooms[0].beds[1])
    await state.discharge()
    expect(state.detailDialogOpen.value).toBe(true)
    expect(state.admissionActionError.value).toBe('仍有未完成任务')
    expect(state.dischargePending.value).toBe(false)
  })
})

describe('结构与床位状态操作', () => {
  it('新增楼栋、楼层、房间和床位保持后端精确载荷', async () => {
    const { state } = mountBeds()
    await flush()

    state.openStructure('building')
    state.structureForm.buildingName = '  B栋  '
    state.structureForm.buildingCode = '  B  '
    await state.submitStructure()
    expect(mocks.createBuilding).toHaveBeenCalledWith({ name: 'B栋', code: 'B' })

    state.openStructure('floor', { buildingId: 1 })
    state.structureForm.floorName = '  二层  '
    state.structureForm.floorNo = 2
    await state.submitStructure()
    expect(mocks.createFloor).toHaveBeenCalledWith({ buildingId: 1, name: '二层', floorNo: 2 })

    state.openStructure('room', { floorId: 11 })
    state.structureForm.roomName = '  102室  '
    state.structureForm.roomNo = '  102  '
    state.structureForm.roomType = 'DOUBLE'
    await state.submitStructure()
    expect(mocks.createRoom).toHaveBeenCalledWith({ floorId: 11, name: '102室', roomNo: '102', roomType: 'DOUBLE' })

    state.openStructure('bed', { roomId: 111 })
    state.structureForm.bedNo = '  03  '
    await state.submitStructure()
    expect(mocks.createBed).toHaveBeenCalledWith({ roomId: 111, bedNo: '03' })
  })

  it('结构保存失败保留弹窗和输入，取消不发送请求', async () => {
    mocks.createBuilding.mockRejectedValue(new Error('楼栋编码已存在'))
    const { state } = mountBeds()
    await flush()
    state.openStructure('building')
    state.structureForm.buildingName = 'A栋'
    state.structureForm.buildingCode = 'A'
    await state.submitStructure()
    expect(state.structureDialogOpen.value).toBe(true)
    expect(state.structureForm.buildingCode).toBe('A')
    expect(state.structureError.value).toBe('楼栋编码已存在')
    state.closeStructure()
    expect(state.structureDialogOpen.value).toBe(false)
    expect(mocks.createBuilding).toHaveBeenCalledTimes(1)
  })

  it('床位启停发送相反状态，并以 pending 守卫阻止重复请求', async () => {
    const pending = deferred<void>()
    mocks.setBedStatus.mockReturnValue(pending.promise)
    const { state } = mountBeds()
    await flush()
    const free = state.buildings.value[0].floors[0].rooms[0].beds[0]
    const toggle = state.toggleBedStatus(free)
    await state.toggleBedStatus(free)
    expect(mocks.setBedStatus).toHaveBeenCalledTimes(1)
    expect(mocks.setBedStatus).toHaveBeenCalledWith(1, 'DISABLED')
    pending.resolve(undefined)
    await toggle
    expect(mocks.layout).toHaveBeenCalledTimes(2)
    expect(state.statusPendingId.value).toBeNull()
  })

  it('无 facility:manage 时不能直接启停床位或新增结构', async () => {
    const { state, notify } = mountBeds({ permissions: ['facility:read'], roles: ['CAREGIVER'] })
    await flush()
    const free = state.buildings.value[0].floors[0].rooms[0].beds[0]
    await state.toggleBedStatus(free)
    state.openStructure('building')
    expect(mocks.setBedStatus).not.toHaveBeenCalled()
    expect(mocks.createBuilding).not.toHaveBeenCalled()
    expect(state.structureDialogOpen.value).toBe(false)
    expect(notify).toHaveBeenCalledWith('warning', '启停床位需要床位结构配置权限')
  })
})
