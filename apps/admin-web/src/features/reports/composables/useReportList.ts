import { computed, onMounted, onScopeDispose, reactive, ref } from 'vue'
import { residentsApi, type Resident } from '@/shared/api/residents'
import { reportsApi, type ReportListItem } from '../api/reports'

/** 报告登记簿、新建弹窗与老人候选加载；不包含任何路由或展示组件依赖。 */
export function useReportList(pending = false) {
  const rows = ref<ReportListItem[]>([])
  const total = ref(0)
  const loading = ref(true)
  const listError = ref('')
  const query = reactive({
    residentId: undefined as number | undefined,
    reviewStatus: pending ? 'PENDING' : '',
    page: 1,
    size: 20
  })

  const createVisible = ref(false)
  const creating = ref(false)
  const createError = ref('')
  const createForm = reactive({ residentId: undefined as number | undefined, title: '' })
  const residents = ref<Resident[]>([])
  const residentsLoading = ref(false)
  const residentsError = ref('')

  let disposed = false
  let listRequest = 0
  let residentsRequest = 0
  let createRequest = 0

  const totalPages = computed(() => Math.max(1, Math.ceil(total.value / query.size)))

  async function load() {
    if (disposed) return
    const request = ++listRequest
    loading.value = true
    listError.value = ''
    try {
      const result = await reportsApi.list({ ...query })
      if (disposed || request !== listRequest) return
      rows.value = result.items
      total.value = result.total
    } catch (error: any) {
      if (!disposed && request === listRequest) listError.value = error?.message ?? '报告列表加载失败，请重试'
    } finally {
      if (!disposed && request === listRequest) loading.value = false
    }
  }

  function setReviewStatus(value: string) {
    if (query.reviewStatus === value) return
    query.reviewStatus = value
    query.page = 1
    void load()
  }

  function goToPage(page: number) {
    const next = Math.min(totalPages.value, Math.max(1, page))
    if (next === query.page || loading.value) return
    query.page = next
    void load()
  }

  async function loadResidents() {
    if (disposed) return
    const request = ++residentsRequest
    residentsLoading.value = true
    residentsError.value = ''
    try {
      const result = await residentsApi.list({ status: 'ACTIVE', size: 100 })
      if (disposed || request !== residentsRequest) return
      residents.value = result.items
    } catch (error: any) {
      if (!disposed && request === residentsRequest) {
        residentsError.value = error?.message ?? '老人候选列表加载失败，请重试'
      }
    } finally {
      if (!disposed && request === residentsRequest) residentsLoading.value = false
    }
  }

  function openCreate() {
    createForm.residentId = undefined
    createForm.title = ''
    createError.value = ''
    createVisible.value = true
    if (!residents.value.length && !residentsLoading.value) void loadResidents()
  }

  function closeCreate() {
    createRequest += 1
    creating.value = false
    createError.value = ''
    createVisible.value = false
  }

  /** 成功时返回新报告 ID，由页面决定如何导航。 */
  async function createReport(): Promise<number | null> {
    const residentId = createForm.residentId
    const title = createForm.title.trim()
    if (!residentId || !title) {
      createError.value = '请选择老人并填写报告名称'
      return null
    }
    if (residentsError.value || residentsLoading.value || creating.value || disposed) return null

    const request = ++createRequest
    creating.value = true
    createError.value = ''
    try {
      const result = await reportsApi.create(residentId, title)
      if (disposed || request !== createRequest) return null
      createVisible.value = false
      return result.id
    } catch (error: any) {
      if (!disposed && request === createRequest) createError.value = error?.message ?? '报告创建失败，请重试'
      return null
    } finally {
      if (!disposed && request === createRequest) creating.value = false
    }
  }

  onMounted(load)
  onScopeDispose(() => {
    disposed = true
    listRequest += 1
    residentsRequest += 1
    createRequest += 1
  })

  return {
    rows,
    total,
    totalPages,
    loading,
    listError,
    query,
    createVisible,
    creating,
    createError,
    createForm,
    residents,
    residentsLoading,
    residentsError,
    load,
    setReviewStatus,
    goToPage,
    loadResidents,
    openCreate,
    closeCreate,
    createReport
  }
}
