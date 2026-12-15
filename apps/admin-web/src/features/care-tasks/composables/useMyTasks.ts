import { computed, onMounted, onScopeDispose, reactive, ref } from 'vue'
import { useAuthStore } from '@/stores/auth'
import { careTasksApi, type TaskDetail, type TaskView } from '@/shared/api/careTasks'
import { todayIso } from '@/shared/types'
import { createCareTaskRequestGuard } from './requestGuards'

/** 护理员本人任务：执行入口权限、当前加载统计、执行记录和请求竞态。 */
export function useMyTasks(overdue = false) {
  const auth = useAuthStore()
  const query = reactive({ overdue, date: todayIso(), status: '', page: 1 })
  const tasks = ref<TaskView[]>([])
  const listTotal = ref(0)
  const loading = ref(false)
  const errorText = ref('')
  const actionVisible = ref(false)
  const actionTask = ref<TaskView | null>(null)
  const detailVisible = ref(false)
  const detailLoading = ref(false)
  const detailError = ref('')
  const detail = ref<TaskDetail | null>(null)
  const requestGuard = createCareTaskRequestGuard()
  let detailRequest = 0
  let detailTask: TaskView | null = null

  const groups = computed(() => {
    const map = new Map<string, TaskView[]>()
    for (const task of tasks.value) {
      const group = map.get(task.windowStart) ?? []
      group.push(task)
      map.set(task.windowStart, group)
    }
    return [...map.entries()].sort(([a], [b]) => a.localeCompare(b))
  })

  const mineStats = computed(() => ({
    done: tasks.value.filter((task) => task.status === 'COMPLETED').length,
    todo: tasks.value.filter((task) => task.status === 'PENDING').length,
    doing: tasks.value.filter((task) => task.status === 'IN_PROGRESS').length,
    total: tasks.value.length
  }))
  const progressPct = computed(() =>
    mineStats.value.total ? Math.round((mineStats.value.done / mineStats.value.total) * 100) : 0
  )
  const statsScope = computed(() => (query.status ? '当前筛选结果' : '当前列表'))
  const hasMoreTasks = computed(() => listTotal.value > tasks.value.length)

  async function load() {
    const request = requestGuard.capture(query)
    loading.value = true
    errorText.value = ''
    try {
      const result = await careTasksApi.list({
        ...(request.overdue ? { overdue: true } : { date: request.date }),
        status: request.status,
        page: request.page,
        size: 100
      })
      if (!requestGuard.isCurrent(request, query)) return
      if (!result.items.length && request.page > 1) {
        query.page = Math.max(1, Math.ceil(result.total / 100))
        void load()
        return
      }
      tasks.value = result.items
      listTotal.value = result.total
    } catch (error: any) {
      if (requestGuard.isCurrent(request, query)) errorText.value = error?.message ?? '任务加载失败'
    } finally {
      if (requestGuard.isCurrent(request, query)) loading.value = false
    }
  }

  function canExecute(task: TaskView) {
    return auth.isCaregiver && !auth.isSupervisor && auth.can('care-task:execute') && task.assigneeId === auth.me?.id
  }

  function openAction(task: TaskView) {
    if (!canExecute(task) || (task.status !== 'PENDING' && task.status !== 'IN_PROGRESS')) return
    actionTask.value = task
    actionVisible.value = true
  }

  function closeAction() {
    actionVisible.value = false
  }

  function updateStartedTask(updated: TaskView) {
    const index = tasks.value.findIndex((task) => task.id === updated.id)
    if (index >= 0) tasks.value.splice(index, 1, updated)
    if (actionTask.value?.id === updated.id) actionTask.value = updated
  }

  function finishAction() {
    actionVisible.value = false
    void load()
  }

  async function openDetail(task: TaskView) {
    const request = ++detailRequest
    detailTask = task
    detailVisible.value = true
    detailLoading.value = true
    detailError.value = ''
    detail.value = null
    try {
      const result = await careTasksApi.detail(task.id)
      if (request === detailRequest) detail.value = result
    } catch (error: any) {
      if (request === detailRequest) detailError.value = error?.message ?? '加载明细失败'
    } finally {
      if (request === detailRequest) detailLoading.value = false
    }
  }

  function retryDetail() {
    if (detailTask) void openDetail(detailTask)
  }

  function closeDetail() {
    detailRequest += 1
    detailVisible.value = false
    detailLoading.value = false
    detailError.value = ''
    detail.value = null
    detailTask = null
  }

  onMounted(load)
  onScopeDispose(() => {
    requestGuard.invalidate()
    detailRequest += 1
  })

  return {
    query,
    tasks,
    listTotal,
    loading,
    errorText,
    groups,
    mineStats,
    progressPct,
    statsScope,
    hasMoreTasks,
    actionVisible,
    actionTask,
    detailVisible,
    detailLoading,
    detailError,
    detail,
    load,
    canExecute,
    openAction,
    closeAction,
    updateStartedTask,
    finishAction,
    openDetail,
    retryDetail,
    closeDetail
  }
}
