import { computed, onMounted, onScopeDispose, ref, watch } from 'vue'
import { useAuthStore } from '@/stores/auth'
import { residentsApi } from '@/shared/api/residents'
import { careTasksApi, type TaskDetail, type TaskView } from '@/shared/api/careTasks'
import { todayIso } from '@/shared/types'
import { dashboardApi, type Charts, type Overview } from '../api/dashboard'

/** 仅搜索当前传入的任务；不去重、不分页，也不修改原数组。 */
export function filterTodayTasks(tasks: TaskView[], search: string): TaskView[] {
  const term = search.trim().toLowerCase()
  if (!term) return tasks
  return tasks.filter((task) => `${task.residentName ?? ''} ${task.careItemName ?? ''}`.toLowerCase().includes(term))
}

/**
 * 首页非可视化状态与请求逻辑。只依赖 Vue、Pinia 和现有 API 模块，
 * 可供不安装 Vue Router 或 Element Plus 的独立应用复用。
 */
export function useDashboard() {
  const auth = useAuthStore()
  const overview = ref<Overview | null>(null)
  const charts = ref<Charts | null>(null)
  const loading = ref(true)
  const errorText = ref('')

  const completionRate = computed(() => {
    const current = overview.value
    if (!current || !current.todayTotalTasks) return 0
    return Math.round((current.todayCompletedTasks / current.todayTotalTasks) * 100)
  })

  const bedRate = computed(() => {
    const current = overview.value
    if (!current || !current.totalBeds) return 0
    return Math.round((current.occupiedBeds / current.totalBeds) * 100)
  })

  const tasks = ref<TaskView[]>([])
  const tasksLoading = ref(false)
  const tasksError = ref('')
  const taskStatusFilter = ref('')
  const taskSearch = ref('')
  const visibleTasks = computed(() => filterTodayTasks(tasks.value, taskSearch.value))
  const bedLabels = ref<Record<number, string>>({})
  const canSeeBed = computed(() => auth.can('admission:read'))
  const taskPath = computed(() => (auth.isCaregiver ? '/my-tasks' : '/care-tasks'))

  const detailVisible = ref(false)
  const detailLoading = ref(false)
  const detailError = ref('')
  const selectedDetail = ref<TaskDetail | null>(null)

  let summaryRequest = 0
  let taskRequest = 0
  let detailRequest = 0

  async function loadBedLabels(items: TaskView[], request: number) {
    if (!canSeeBed.value) return
    const labels = await Promise.all(
      [...new Set(items.map((task) => task.residentId))].map(async (id) => {
        try {
          const admission = await residentsApi.currentAdmission(id)
          return [id, admission?.bedLabel || '未入住'] as const
        } catch {
          return [id, '暂不可用'] as const
        }
      })
    )
    if (request === taskRequest) bedLabels.value = Object.fromEntries(labels)
  }

  async function loadTasks() {
    if (!auth.can('care-task:read')) return
    const request = ++taskRequest
    tasksLoading.value = true
    tasksError.value = ''
    try {
      const result = await careTasksApi.list({
        date: todayIso(),
        status: taskStatusFilter.value || undefined,
        page: 1,
        size: 5
      })
      if (request === taskRequest) {
        tasks.value = result.items
        bedLabels.value = {}
        void loadBedLabels(result.items, request)
      }
    } catch (error: any) {
      if (request === taskRequest) tasksError.value = error?.message ?? '任务加载失败'
    } finally {
      if (request === taskRequest) tasksLoading.value = false
    }
  }

  async function openDetail(task: TaskView) {
    const request = ++detailRequest
    selectedDetail.value = null
    detailError.value = ''
    detailLoading.value = true
    detailVisible.value = true
    try {
      const detail = await careTasksApi.detail(task.id)
      if (request === detailRequest) selectedDetail.value = detail
    } catch (error: any) {
      if (request === detailRequest) detailError.value = error?.message ?? '任务详情加载失败'
    } finally {
      if (request === detailRequest) detailLoading.value = false
    }
  }

  function closeDetail() {
    detailRequest++
    detailVisible.value = false
    detailLoading.value = false
    selectedDetail.value = null
    detailError.value = ''
  }

  async function load() {
    const request = ++summaryRequest
    loading.value = true
    errorText.value = ''
    void loadTasks()
    try {
      const [nextOverview, nextCharts] = await Promise.all([dashboardApi.overview(), dashboardApi.charts(7)])
      if (request === summaryRequest) {
        overview.value = nextOverview
        charts.value = nextCharts
      }
    } catch (error: any) {
      if (request === summaryRequest) errorText.value = error?.message ?? '统计加载失败'
    } finally {
      if (request === summaryRequest) loading.value = false
    }
  }

  watch(taskStatusFilter, () => {
    void loadTasks()
  })

  onMounted(load)
  watch(
    () => auth.me?.id,
    () => {
      taskRequest++
      closeDetail()
      tasks.value = []
      bedLabels.value = {}
      overview.value = null
      charts.value = null
      void load()
    }
  )

  onScopeDispose(() => {
    summaryRequest++
    taskRequest++
    detailRequest++
  })

  return {
    overview,
    charts,
    loading,
    errorText,
    completionRate,
    bedRate,
    tasks,
    visibleTasks,
    tasksLoading,
    tasksError,
    taskStatusFilter,
    taskSearch,
    bedLabels,
    canSeeBed,
    taskPath,
    detailVisible,
    detailLoading,
    detailError,
    selectedDetail,
    load,
    loadTasks,
    openDetail,
    closeDetail
  }
}
