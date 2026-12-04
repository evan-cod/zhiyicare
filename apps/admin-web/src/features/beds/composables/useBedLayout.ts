import { computed, onMounted, onScopeDispose, reactive, ref, watch } from 'vue'
import { useAuthStore } from '@/stores/auth'
import { residentsApi, type Admission, type Resident } from '@/shared/api/residents'
import {
  bedsApi,
  type Bed,
  type BedOption,
  type Building,
  type StructureBed,
  type StructureBuilding,
  type StructureFloor
} from '../api/beds'

export type BedTone = 'free' | 'occupied' | 'opaque' | 'disabled'
export type StructureKind = 'building' | 'floor' | 'room' | 'bed'
export type BedNoticeTone = 'success' | 'info' | 'warning'

export interface OccupancySummary {
  total: number
  free: number
  occupied: number
  disabled: number
}

export interface StructureSummary {
  total: number
  enabled: number
  disabled: number
}

/** DISABLED 优先于 occupancy；全空 occupancy 只表示受限占用，不能推断老人身份。 */
export function bedTone(bed: Pick<Bed, 'status' | 'occupancy'>): BedTone {
  if (bed.status === 'DISABLED') return 'disabled'
  if (!bed.occupancy) return 'free'
  if (bed.occupancy.residentId || bed.occupancy.residentName) return 'occupied'
  return 'opaque'
}

export function bedLabel(bed: Bed): string {
  const tone = bedTone(bed)
  if (tone === 'disabled') return '停用'
  if (tone === 'free') return '空闲'
  if (tone === 'opaque') return '信息受限'
  return bed.occupancy?.residentName ?? '在住'
}

export function summarizeBuilding(building: Building | null | undefined): OccupancySummary {
  const beds = (building?.floors ?? []).flatMap((floor) => floor.rooms.flatMap((room) => room.beds))
  return {
    total: beds.length,
    free: beds.filter((bed) => bedTone(bed) === 'free').length,
    occupied: beds.filter((bed) => bedTone(bed) === 'occupied' || bedTone(bed) === 'opaque').length,
    disabled: beds.filter((bed) => bedTone(bed) === 'disabled').length
  }
}

export function summarizeStructure(building: StructureBuilding | null | undefined): StructureSummary {
  const beds = (building?.floors ?? []).flatMap((floor) => floor.rooms.flatMap((room) => room.beds))
  return {
    total: beds.length,
    enabled: beds.filter((bed) => bed.status === 'ENABLED').length,
    disabled: beds.filter((bed) => bed.status === 'DISABLED').length
  }
}

export function floorBedCount(floor: { rooms: Array<{ beds: unknown[] }> } | StructureFloor): number {
  return floor.rooms.reduce((total, room) => total + room.beds.length, 0)
}

function messageOf(error: unknown, fallback: string): string {
  return error instanceof Error && error.message ? error.message : fallback
}

interface UseBedLayoutOptions {
  notify?: (tone: BedNoticeTone, message: string) => void
}

/**
 * 床位页全部非视觉行为。新展示层只绑定这里的状态与方法，
 * 不直接编排床位、老人或入住接口。
 */
export function useBedLayout(options: UseBedLayoutOptions = {}) {
  const auth = useAuthStore()
  const notify = options.notify ?? (() => undefined)

  const canViewOccupancy = computed(() => auth.can('facility:read'))
  const canStructure = computed(() => auth.can('facility:manage'))
  const canManageAdmission = computed(() => auth.can('admission:manage'))

  const buildings = ref<Building[]>([])
  const structure = ref<StructureBuilding[]>([])
  const activeBuildingId = ref<number | null>(null)
  const loading = ref(false)
  const loadError = ref('')
  const statusError = ref('')
  const statusPendingId = ref<number | null>(null)

  const currentBuilding = computed(
    () => buildings.value.find((building) => building.buildingId === activeBuildingId.value) ?? null
  )
  const currentStructureBuilding = computed(
    () => structure.value.find((building) => building.buildingId === activeBuildingId.value) ?? null
  )
  const directoryBuildings = computed<Array<Building | StructureBuilding>>(() =>
    canViewOccupancy.value ? buildings.value : structure.value
  )
  const occupancySummary = computed(() => summarizeBuilding(currentBuilding.value))
  const structureSummary = computed(() => summarizeStructure(currentStructureBuilding.value))
  const usagePct = computed(() => {
    const summary = occupancySummary.value
    return summary.total ? Math.round((summary.occupied / summary.total) * 100) : 0
  })
  const floorOptions = computed(() =>
    directoryBuildings.value.flatMap((building) =>
      building.floors.map((floor) => ({
        id: floor.id,
        buildingId: building.buildingId,
        label: `${building.buildingName} / ${floor.name}`
      }))
    )
  )
  const roomOptions = computed(() =>
    directoryBuildings.value.flatMap((building) =>
      building.floors.flatMap((floor) =>
        floor.rooms.map((room) => ({
          id: room.id,
          floorId: floor.id,
          label: `${building.buildingName} / ${floor.name} / ${room.name}`
        }))
      )
    )
  )

  let layoutRequest = 0
  let disposed = false

  async function load() {
    const request = ++layoutRequest
    loading.value = true
    loadError.value = ''

    if (!canViewOccupancy.value && !canStructure.value) {
      buildings.value = []
      structure.value = []
      activeBuildingId.value = null
      loading.value = false
      loadError.value = '当前账号没有床位查看或结构配置权限'
      return
    }

    try {
      if (canViewOccupancy.value) {
        const result = await bedsApi.layout()
        if (disposed || request !== layoutRequest) return
        buildings.value = result
        structure.value = []
        if (!result.some((building) => building.buildingId === activeBuildingId.value)) {
          activeBuildingId.value = result[0]?.buildingId ?? null
        }
      } else {
        const result = await bedsApi.structure()
        if (disposed || request !== layoutRequest) return
        structure.value = result
        buildings.value = []
        if (!result.some((building) => building.buildingId === activeBuildingId.value)) {
          activeBuildingId.value = result[0]?.buildingId ?? null
        }
      }
    } catch (error) {
      if (!disposed && request === layoutRequest) loadError.value = messageOf(error, '床位数据加载失败')
    } finally {
      if (!disposed && request === layoutRequest) loading.value = false
    }
  }

  // 入住登记
  const admitDialogOpen = ref(false)
  const admitBed = ref<Bed | null>(null)
  const residentOptions = ref<Resident[]>([])
  const selectedResidentId = ref<number | null>(null)
  const admitNote = ref('')
  const residentsLoading = ref(false)
  const admitError = ref('')
  const admitPending = ref(false)
  let residentsRequest = 0

  async function loadResidentOptions() {
    if (!admitDialogOpen.value) return
    const request = ++residentsRequest
    residentsLoading.value = true
    admitError.value = ''
    try {
      const result = await residentsApi.list({ status: 'ACTIVE', size: 100 })
      if (!disposed && request === residentsRequest) residentOptions.value = result.items
    } catch (error) {
      if (!disposed && request === residentsRequest) {
        residentOptions.value = []
        admitError.value = messageOf(error, '在册老人加载失败')
      }
    } finally {
      if (!disposed && request === residentsRequest) residentsLoading.value = false
    }
  }

  async function openAdmit(bed: Bed) {
    if (!canManageAdmission.value) {
      notify('info', '办理入住需要入住管理权限')
      return
    }
    if (bedTone(bed) !== 'free') {
      notify('warning', bed.status === 'DISABLED' ? '该床位已停用' : '该床位已被占用')
      return
    }
    admitBed.value = bed
    selectedResidentId.value = null
    admitNote.value = ''
    residentOptions.value = []
    admitError.value = ''
    admitDialogOpen.value = true
    await loadResidentOptions()
  }

  function closeAdmit() {
    if (admitPending.value) return
    residentsRequest++
    admitDialogOpen.value = false
    admitBed.value = null
    residentOptions.value = []
    selectedResidentId.value = null
    admitNote.value = ''
    admitError.value = ''
    residentsLoading.value = false
  }

  async function submitAdmit() {
    if (admitPending.value) return
    if (!selectedResidentId.value || !admitBed.value) {
      admitError.value = '请选择入住老人'
      return
    }
    admitPending.value = true
    admitError.value = ''
    try {
      await bedsApi.admit(selectedResidentId.value, admitBed.value.id, admitNote.value.trim() || undefined)
      if (disposed) return
      notify('success', '入住登记完成')
      admitDialogOpen.value = false
      residentsRequest++
      await load()
    } catch (error) {
      if (!disposed) admitError.value = messageOf(error, '入住失败')
    } finally {
      if (!disposed) admitPending.value = false
    }
  }

  // 在住详情、转床和退住
  const detailDialogOpen = ref(false)
  const detailBed = ref<Bed | null>(null)
  const currentAdmission = ref<Admission | null>(null)
  const detailLoading = ref(false)
  const detailError = ref('')
  const admissionActionError = ref('')
  const dischargePending = ref(false)
  let admissionDetailRequest = 0

  async function loadCurrentAdmission() {
    const residentId = detailBed.value?.occupancy?.residentId
    if (!detailDialogOpen.value || !residentId) return
    const request = ++admissionDetailRequest
    detailLoading.value = true
    detailError.value = ''
    currentAdmission.value = null
    try {
      const result = await residentsApi.currentAdmission(residentId)
      if (!disposed && request === admissionDetailRequest) {
        currentAdmission.value = result
        if (!result) detailError.value = '未找到在住记录'
      }
    } catch (error) {
      if (!disposed && request === admissionDetailRequest) {
        detailError.value = messageOf(error, '在住记录加载失败')
      }
    } finally {
      if (!disposed && request === admissionDetailRequest) detailLoading.value = false
    }
  }

  async function openOccupied(bed: Bed) {
    if (bedTone(bed) !== 'occupied' || !bed.occupancy?.residentId) {
      notify('info', '该床位已占用，入住信息不在你的负责范围内')
      return
    }
    detailBed.value = bed
    currentAdmission.value = null
    detailError.value = ''
    admissionActionError.value = ''
    detailDialogOpen.value = true
    await loadCurrentAdmission()
  }

  function closeDetail() {
    if (dischargePending.value) return
    admissionDetailRequest++
    detailDialogOpen.value = false
    detailBed.value = null
    currentAdmission.value = null
    detailLoading.value = false
    detailError.value = ''
    admissionActionError.value = ''
  }

  async function discharge() {
    if (dischargePending.value || !canManageAdmission.value || !currentAdmission.value) return
    const admissionId = currentAdmission.value.id
    const name = detailBed.value?.occupancy?.residentName ?? '该老人'
    // 原生 confirm 的取消是正常分支：不调用接口、不关闭详情，也不显示错误。
    if (!window.confirm(`确认为${name}办理退住？退住后当前床位将释放。`)) return

    dischargePending.value = true
    admissionActionError.value = ''
    try {
      await bedsApi.discharge(admissionId, '床位管理页操作')
      if (disposed) return
      notify('success', '已办理退住')
      detailDialogOpen.value = false
      admissionDetailRequest++
      await load()
    } catch (error) {
      if (!disposed) admissionActionError.value = messageOf(error, '退住失败')
    } finally {
      if (!disposed) dischargePending.value = false
    }
  }

  const transferDialogOpen = ref(false)
  const transferTarget = ref<{ admissionId: number; name: string } | null>(null)
  const availableBeds = ref<BedOption[]>([])
  const selectedTransferBedId = ref<number | null>(null)
  const transferReason = ref('')
  const availableLoading = ref(false)
  const transferError = ref('')
  const transferPending = ref(false)
  let availableBedsRequest = 0

  async function loadAvailableBeds() {
    if (!transferDialogOpen.value) return
    const request = ++availableBedsRequest
    availableLoading.value = true
    transferError.value = ''
    try {
      const result = await bedsApi.available()
      if (!disposed && request === availableBedsRequest) availableBeds.value = result.items
    } catch (error) {
      if (!disposed && request === availableBedsRequest) {
        availableBeds.value = []
        transferError.value = messageOf(error, '空闲床位加载失败')
      }
    } finally {
      if (!disposed && request === availableBedsRequest) availableLoading.value = false
    }
  }

  async function openTransfer() {
    if (!canManageAdmission.value || !currentAdmission.value || !detailBed.value) return
    transferTarget.value = {
      admissionId: currentAdmission.value.id,
      name: detailBed.value.occupancy?.residentName ?? '在住老人'
    }
    selectedTransferBedId.value = null
    transferReason.value = ''
    availableBeds.value = []
    transferError.value = ''
    transferDialogOpen.value = true
    closeDetail()
    await loadAvailableBeds()
  }

  function closeTransfer() {
    if (transferPending.value) return
    availableBedsRequest++
    transferDialogOpen.value = false
    transferTarget.value = null
    availableBeds.value = []
    selectedTransferBedId.value = null
    transferReason.value = ''
    transferError.value = ''
    availableLoading.value = false
  }

  async function submitTransfer() {
    if (transferPending.value) return
    if (!transferTarget.value || !selectedTransferBedId.value) {
      transferError.value = '请选择目标床位'
      return
    }
    transferPending.value = true
    transferError.value = ''
    try {
      await bedsApi.transfer(
        transferTarget.value.admissionId,
        selectedTransferBedId.value,
        transferReason.value.trim() || undefined
      )
      if (disposed) return
      notify('success', '转床完成')
      transferDialogOpen.value = false
      availableBedsRequest++
      await load()
    } catch (error) {
      if (!disposed) transferError.value = messageOf(error, '转床失败')
    } finally {
      if (!disposed) transferPending.value = false
    }
  }

  async function activateBed(bed: Bed) {
    const tone = bedTone(bed)
    if (tone === 'free') return openAdmit(bed)
    if (tone === 'occupied') return openOccupied(bed)
    if (tone === 'opaque') {
      notify('info', '该床位已占用，入住信息不在你的负责范围内')
      return
    }
    if (canStructure.value) return toggleBedStatus(bed)
    notify('info', '床位已停用')
  }

  // 楼栋、楼层、房间、床位结构配置
  const structureDialogOpen = ref(false)
  const structureKind = ref<StructureKind>('building')
  const structurePending = ref(false)
  const structureError = ref('')
  const structureForm = reactive({
    buildingName: '',
    buildingCode: '',
    buildingId: null as number | null,
    floorName: '',
    floorNo: 1,
    floorId: null as number | null,
    roomName: '',
    roomNo: '',
    roomType: 'MULTI' as 'SINGLE' | 'DOUBLE' | 'MULTI',
    roomId: null as number | null,
    bedNo: ''
  })

  function openStructure(
    kind: StructureKind,
    context: { buildingId?: number; floorId?: number; roomId?: number } = {}
  ) {
    if (!canStructure.value) {
      notify('warning', '结构配置需要床位结构配置权限')
      return
    }
    if (structurePending.value) return
    structureKind.value = kind
    structureError.value = ''
    structureForm.buildingName = ''
    structureForm.buildingCode = ''
    structureForm.buildingId = context.buildingId ?? activeBuildingId.value
    structureForm.floorName = ''
    structureForm.floorNo = 1
    structureForm.floorId = context.floorId ?? floorOptions.value[0]?.id ?? null
    structureForm.roomName = ''
    structureForm.roomNo = ''
    structureForm.roomType = 'MULTI'
    structureForm.roomId = context.roomId ?? roomOptions.value[0]?.id ?? null
    structureForm.bedNo = ''
    structureDialogOpen.value = true
  }

  function closeStructure() {
    if (structurePending.value) return
    structureDialogOpen.value = false
    structureError.value = ''
  }

  async function submitStructure() {
    if (structurePending.value || !canStructure.value) return
    structureError.value = ''
    try {
      structurePending.value = true
      if (structureKind.value === 'building') {
        const name = structureForm.buildingName.trim()
        const code = structureForm.buildingCode.trim()
        if (!name || !code) {
          structureError.value = '请填写楼栋名称与编码'
          return
        }
        await bedsApi.createBuilding({ name, code })
      } else if (structureKind.value === 'floor') {
        const name = structureForm.floorName.trim()
        const floorNo = Number(structureForm.floorNo)
        if (!structureForm.buildingId || !name || !Number.isInteger(floorNo)) {
          structureError.value = '请选择楼栋，并填写楼层名称与整数楼层号'
          return
        }
        await bedsApi.createFloor({ buildingId: structureForm.buildingId, name, floorNo })
      } else if (structureKind.value === 'room') {
        const name = structureForm.roomName.trim()
        const roomNo = structureForm.roomNo.trim()
        if (!structureForm.floorId || !name || !roomNo) {
          structureError.value = '请选择楼层，并填写房间名称与房号'
          return
        }
        await bedsApi.createRoom({
          floorId: structureForm.floorId,
          name,
          roomNo,
          roomType: structureForm.roomType
        })
      } else {
        const bedNo = structureForm.bedNo.trim()
        if (!structureForm.roomId || !bedNo) {
          structureError.value = '请选择房间并填写床号'
          return
        }
        await bedsApi.createBed({ roomId: structureForm.roomId, bedNo })
      }
      if (disposed) return
      const labels: Record<StructureKind, string> = { building: '楼栋', floor: '楼层', room: '房间', bed: '床位' }
      notify('success', `${labels[structureKind.value]}已创建`)
      structureDialogOpen.value = false
      await load()
    } catch (error) {
      if (!disposed) structureError.value = messageOf(error, '结构保存失败')
    } finally {
      if (!disposed) structurePending.value = false
    }
  }

  async function toggleBedStatus(bed: StructureBed | Bed) {
    if (!canStructure.value) {
      notify('warning', '启停床位需要床位结构配置权限')
      return
    }
    if (statusPendingId.value !== null) return
    const next = bed.status === 'ENABLED' ? 'DISABLED' : 'ENABLED'
    statusPendingId.value = bed.id
    statusError.value = ''
    try {
      await bedsApi.setBedStatus(bed.id, next)
      if (disposed) return
      notify('success', next === 'DISABLED' ? '床位已停用' : '床位已启用')
      await load()
    } catch (error) {
      if (!disposed) statusError.value = messageOf(error, '床位状态更新失败')
    } finally {
      if (!disposed) statusPendingId.value = null
    }
  }

  onMounted(load)
  watch(
    () => auth.me?.id,
    () => {
      void load()
    }
  )
  onScopeDispose(() => {
    disposed = true
    layoutRequest++
    residentsRequest++
    admissionDetailRequest++
    availableBedsRequest++
  })

  return {
    canViewOccupancy,
    canStructure,
    canManageAdmission,
    buildings,
    structure,
    activeBuildingId,
    loading,
    loadError,
    statusError,
    statusPendingId,
    currentBuilding,
    currentStructureBuilding,
    directoryBuildings,
    occupancySummary,
    structureSummary,
    usagePct,
    floorOptions,
    roomOptions,
    load,
    admitDialogOpen,
    admitBed,
    residentOptions,
    selectedResidentId,
    admitNote,
    residentsLoading,
    admitError,
    admitPending,
    openAdmit,
    closeAdmit,
    loadResidentOptions,
    submitAdmit,
    detailDialogOpen,
    detailBed,
    currentAdmission,
    detailLoading,
    detailError,
    admissionActionError,
    dischargePending,
    openOccupied,
    closeDetail,
    loadCurrentAdmission,
    discharge,
    transferDialogOpen,
    transferTarget,
    availableBeds,
    selectedTransferBedId,
    transferReason,
    availableLoading,
    transferError,
    transferPending,
    openTransfer,
    closeTransfer,
    loadAvailableBeds,
    submitTransfer,
    activateBed,
    structureDialogOpen,
    structureKind,
    structurePending,
    structureError,
    structureForm,
    openStructure,
    closeStructure,
    submitStructure,
    toggleBedStatus
  }
}
