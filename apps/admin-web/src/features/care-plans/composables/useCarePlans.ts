import { computed, onMounted, onScopeDispose, ref, watch } from 'vue'
import { useAuthStore } from '@/stores/auth'
import { residentsApi as defaultResidentsApi, type Resident } from '@/shared/api/residents'
import { careTasksApi as defaultCareTasksApi, type BatchResponse } from '@/shared/api/careTasks'
import { toast } from '@/ui/composables/toast'
import { carePlansApi as defaultCarePlansApi, type CareItem, type CarePlan, type PlanItem } from '../api/carePlans'

interface PlanDraft {
  startDate: string
  endDate: string
  note: string
  items: PlanItem[]
}

interface GenerateForm {
  planId: number | null
  fromDate: string
  toDate: string
}

interface CarePlanNotifications {
  success(message: string): void
  error(message: string): void
  warning(message: string): void
}

interface CarePlanWorkspaceOptions {
  plansApi?: Pick<typeof defaultCarePlansApi, 'items' | 'byResident' | 'create' | 'publish'>
  residentsApi?: Pick<typeof defaultResidentsApi, 'list'>
  tasksApi?: Pick<typeof defaultCareTasksApi, 'batch'>
  notifications?: CarePlanNotifications
  now?: () => Date
  confirmPublish?: (message: string) => boolean
}

function errorMessage(error: any, fallback: string): string {
  return error?.message ?? fallback
}

function shanghaiDate(value: Date): string {
  const parts = new Intl.DateTimeFormat('en', {
    timeZone: 'Asia/Shanghai',
    year: 'numeric',
    month: '2-digit',
    day: '2-digit'
  }).formatToParts(value)
  const date = Object.fromEntries(parts.map(({ type, value }) => [type, value]))
  return `${date.year}-${date.month}-${date.day}`
}

function plusCalendarDays(date: string, days: number): string {
  const [year, month, day] = date.split('-').map(Number)
  const result = new Date(Date.UTC(year!, month! - 1, day! + days))
  const parts = new Intl.DateTimeFormat('en', {
    timeZone: 'UTC',
    year: 'numeric',
    month: '2-digit',
    day: '2-digit'
  }).formatToParts(result)
  const value = Object.fromEntries(parts.map(({ type, value }) => [type, value]))
  return `${value.year}-${value.month}-${value.day}`
}

export function createBlankPlanItem(careItemId = 0): PlanItem {
  return { careItemId, frequency: '每日一次', timeSlots: '08:00', assigneeId: null }
}

export function createPlanDraft(careItems: CareItem[], now = new Date()): PlanDraft {
  return {
    startDate: shanghaiDate(now),
    endDate: '',
    note: '',
    items: [createBlankPlanItem(careItems[0]?.id ?? 0)]
  }
}

/** 保留原创建接口字段：空可选值传 undefined，列表展示字段不进入请求体。 */
export function createPlanPayload(residentId: number, draft: PlanDraft): Record<string, unknown> {
  return {
    residentId,
    startDate: draft.startDate,
    endDate: draft.endDate || undefined,
    note: draft.note || undefined,
    items: draft.items.map((item) => ({
      careItemId: item.careItemId,
      frequency: item.frequency,
      timeSlots: item.timeSlots,
      assigneeId: item.assigneeId ?? undefined
    }))
  }
}

/** 与原页面一致：今天起，向后 6 天，共 7 个自然日。 */
export function defaultGenerationRange(now = new Date()): Pick<GenerateForm, 'fromDate' | 'toDate'> {
  return {
    fromDate: shanghaiDate(now),
    toDate: plusCalendarDays(shanghaiDate(now), 6)
  }
}

/**
 * 护理计划工作区的业务状态。展示层只绑定这里的表单、状态和动作，
 * 不复制老人候选、请求竞态、发布或批量生成逻辑。
 */
export function useCarePlans(options: CarePlanWorkspaceOptions = {}) {
  const auth = useAuthStore()
  const plansApi = options.plansApi ?? defaultCarePlansApi
  const residentsApi = options.residentsApi ?? defaultResidentsApi
  const tasksApi = options.tasksApi ?? defaultCareTasksApi
  const notifications = options.notifications ?? toast
  const now = options.now ?? (() => new Date())
  const confirmPublish = options.confirmPublish ?? ((message: string) => window.confirm(message))

  const residents = ref<Resident[]>([])
  const selectedResident = ref<number | null>(null)
  const plans = ref<CarePlan[]>([])
  const careItems = ref<CareItem[]>([])
  const residentsLoading = ref(true)
  const loading = ref(false)
  const residentsError = ref('')
  const planError = ref('')

  const canManagePlans = computed(() => auth.can('care-plan:manage'))
  const canGenerateTasks = computed(() => auth.can('care-task:create'))
  const selectedResidentInfo = computed(
    () => residents.value.find((resident) => resident.id === selectedResident.value) ?? null
  )

  const createVisible = ref(false)
  const saving = ref(false)
  const createError = ref('')
  const form = ref<PlanDraft>(createPlanDraft([], now()))

  const publishingPlanId = ref<number | null>(null)
  const publishError = ref('')

  const generateVisible = ref(false)
  const generateForm = ref<GenerateForm>({ planId: null, fromDate: '', toDate: '' })
  const batchResult = ref<BatchResponse | null>(null)
  const generating = ref(false)
  const generateError = ref('')

  let residentRequest = 0
  let planRequest = 0
  let createRequest = 0
  let publishRequest = 0
  let generationRequest = 0
  let scopeActive = true

  async function loadPlans() {
    const request = ++planRequest
    const residentId = selectedResident.value
    plans.value = []
    planError.value = ''
    publishError.value = ''
    if (!residentId) {
      loading.value = false
      return
    }
    loading.value = true
    try {
      const result = await plansApi.byResident(residentId)
      if (scopeActive && request === planRequest && selectedResident.value === residentId) {
        plans.value = result
      }
    } catch (error: any) {
      if (scopeActive && request === planRequest && selectedResident.value === residentId) {
        planError.value = errorMessage(error, '计划加载失败')
        notifications.error(planError.value)
      }
    } finally {
      if (scopeActive && request === planRequest && selectedResident.value === residentId) {
        loading.value = false
      }
    }
  }

  async function loadResidents() {
    const request = ++residentRequest
    residentsLoading.value = true
    residentsError.value = ''
    try {
      const result = await residentsApi.list({ status: 'ACTIVE', size: 100 })
      if (!scopeActive || request !== residentRequest) return
      residents.value = result.items
      if (!selectedResident.value && residents.value.length) {
        // 优先选中已有计划的老人；单个候选探测失败与原页面一样按无计划处理。
        const probe = await Promise.all(
          residents.value.map((resident) =>
            plansApi
              .byResident(resident.id)
              .then((list) => ({ id: resident.id, count: list.length }))
              .catch(() => ({ id: resident.id, count: 0 }))
          )
        )
        if (!scopeActive || request !== residentRequest || selectedResident.value) return
        const candidate = probe.find((entry) => entry.count > 0) ?? probe[0]
        selectedResident.value = candidate?.id ?? null
      }
    } catch (error: any) {
      if (scopeActive && request === residentRequest) {
        residentsError.value = errorMessage(error, '老人列表加载失败')
        notifications.error(residentsError.value)
      }
    } finally {
      if (scopeActive && request === residentRequest) residentsLoading.value = false
    }
  }

  function openCreate() {
    if (!canManagePlans.value || !selectedResident.value || saving.value) return
    createRequest++
    form.value = createPlanDraft(careItems.value, now())
    createError.value = ''
    createVisible.value = true
  }

  function closeCreate() {
    createRequest++
    createVisible.value = false
    saving.value = false
    createError.value = ''
  }

  async function submitPlan(): Promise<boolean> {
    if (!canManagePlans.value || saving.value) return false
    const residentId = selectedResident.value
    if (!residentId) return false
    if (!form.value.items.length) {
      createError.value = '至少一个护理项目'
      notifications.warning(createError.value)
      return false
    }

    const request = ++createRequest
    saving.value = true
    createError.value = ''
    try {
      await plansApi.create(createPlanPayload(residentId, form.value))
      if (!scopeActive || request !== createRequest) return false
      notifications.success('草稿已创建')
      createVisible.value = false
      if (selectedResident.value === residentId) void loadPlans()
      return true
    } catch (error: any) {
      if (scopeActive && request === createRequest) {
        createError.value = errorMessage(error, '创建失败')
        notifications.error(createError.value)
      }
      return false
    } finally {
      if (scopeActive && request === createRequest) saving.value = false
    }
  }

  async function publish(plan: CarePlan): Promise<boolean> {
    if (!canManagePlans.value || plan.status !== 'DRAFT' || publishingPlanId.value !== null) return false
    if (!confirmPublish('发布后同老人其它已发布计划将归档，确认继续？')) return false

    const request = ++publishRequest
    const residentId = selectedResident.value
    publishingPlanId.value = plan.id
    publishError.value = ''
    try {
      await plansApi.publish(plan.id)
      if (!scopeActive || request !== publishRequest) return false
      notifications.success('已发布')
      if (selectedResident.value === residentId) void loadPlans()
      return true
    } catch (error: any) {
      if (scopeActive && request === publishRequest) {
        publishError.value = errorMessage(error, '发布失败')
        notifications.error(publishError.value)
      }
      return false
    } finally {
      if (scopeActive && request === publishRequest) publishingPlanId.value = null
    }
  }

  function openGenerate(plan: CarePlan) {
    if (!canGenerateTasks.value || plan.status !== 'ACTIVE') return
    generationRequest++
    generating.value = false
    generateForm.value = { planId: plan.id, ...defaultGenerationRange(now()) }
    batchResult.value = null
    generateError.value = ''
    generateVisible.value = true
  }

  function closeGenerate() {
    generationRequest++
    generateVisible.value = false
    generating.value = false
    generateError.value = ''
  }

  async function doGenerate(): Promise<boolean> {
    const current = generateForm.value
    if (!canGenerateTasks.value || !current.planId || generating.value || !generateVisible.value) return false

    const request = ++generationRequest
    const planId = current.planId
    const fromDate = current.fromDate
    const toDate = current.toDate
    generating.value = true
    batchResult.value = null
    generateError.value = ''
    try {
      const result = await tasksApi.batch(planId, fromDate, toDate)
      if (!scopeActive || request !== generationRequest) return false
      batchResult.value = result
      if (result.totalFailed === 0) {
        notifications.success(`生成完成：新建 ${result.totalCreated}，已存在 ${result.totalExisting}`)
      } else {
        notifications.warning(
          `部分完成：新建 ${result.totalCreated}，已存在 ${result.totalExisting}，失败 ${result.totalFailed}`
        )
      }
      return true
    } catch (error: any) {
      if (scopeActive && request === generationRequest) {
        generateError.value = errorMessage(error, '生成失败')
        notifications.error(generateError.value)
      }
      return false
    } finally {
      if (scopeActive && request === generationRequest) generating.value = false
    }
  }

  watch(selectedResident, () => {
    void loadPlans()
  })

  onMounted(async () => {
    const items = await plansApi.items().catch(() => [])
    if (!scopeActive) return
    careItems.value = items
    await loadResidents()
  })

  onScopeDispose(() => {
    scopeActive = false
    residentRequest++
    planRequest++
    createRequest++
    publishRequest++
    generationRequest++
  })

  return {
    residents,
    selectedResident,
    selectedResidentInfo,
    plans,
    careItems,
    residentsLoading,
    loading,
    residentsError,
    planError,
    canManagePlans,
    canGenerateTasks,
    createVisible,
    saving,
    createError,
    form,
    publishingPlanId,
    publishError,
    generateVisible,
    generateForm,
    batchResult,
    generating,
    generateError,
    loadResidents,
    loadPlans,
    openCreate,
    closeCreate,
    submitPlan,
    publish,
    openGenerate,
    closeGenerate,
    doGenerate
  }
}
