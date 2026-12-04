import { computed, onMounted, onScopeDispose, reactive, ref } from 'vue'
import { useAuthStore } from '@/stores/auth'
import { careTasksApi, type TaskView } from '@/shared/api/careTasks'
import { residentsApi, type Caregiver } from '@/shared/api/residents'
import { todayIso } from '@/shared/types'
import { toast } from '@/ui/composables/toast'
import { createCareTaskRequestGuard } from './requestGuards'

/** 主管全机构任务：筛选、分页、当前列表统计及仅主管可用的管理操作。 */
export function useCareTasks() {
  const auth = useAuthStore()
  const query = reactive({ date: todayIso(), status: '', page: 1, size: 30 })
  const tasks = ref<TaskView[]>([])
  const total = ref(0)
  const loading = ref(false)
  const errorText = ref('')
  const caregivers = ref<Caregiver[]>([])
  const actionPending = ref(false)
  const requestGuard = createCareTaskRequestGuard()

  const canManage = computed(() => auth.can('care-task:manage'))
  const dayStats = computed(() => {
    const stats = { total: tasks.value.length, completed: 0, pending: 0, inProgress: 0, cancelled: 0 }
    for (const task of tasks.value) {
      if (task.status === 'COMPLETED') stats.completed += 1
      else if (task.status === 'PENDING') stats.pending += 1
      else if (task.status === 'IN_PROGRESS') stats.inProgress += 1
      else if (task.status === 'CANCELLED') stats.cancelled += 1
    }
    return stats
  })
  const completionPct = computed(() =>
    dayStats.value.total ? Math.round((dayStats.value.completed / dayStats.value.total) * 100) : 0
  )
  const pageCount = computed(() => Math.max(1, Math.ceil(total.value / query.size)))
  const hasMoreTasks = computed(() => total.value > tasks.value.length)

  async function load() {
    const request = requestGuard.capture(query)
    loading.value = true
    errorText.value = ''
    try {
      const result = await careTasksApi.list({
        date: request.date,
        status: request.status,
        page: request.page,
        size: query.size
      })
      if (!requestGuard.isCurrent(request, query)) return
      tasks.value = result.items
      total.value = result.total
    } catch (error: any) {
      if (requestGuard.isCurrent(request, query)) errorText.value = error?.message ?? '任务加载失败'
    } finally {
      if (requestGuard.isCurrent(request, query)) loading.value = false
    }
  }

  function resetAndLoad() {
    query.page = 1
    void load()
  }

  function setPage(page: number) {
    const nextPage = Math.min(Math.max(1, page), pageCount.value)
    if (nextPage === query.page) return
    query.page = nextPage
    void load()
  }

  async function runManagementAction(action: () => Promise<unknown>, successText: string, errorText: string) {
    if (!canManage.value || actionPending.value) return false
    actionPending.value = true
    try {
      await action()
    } catch (error: any) {
      toast.error(error?.message ?? errorText)
      actionPending.value = false
      return false
    }
    actionPending.value = false
    toast.success(successText)
    void load()
    return true
  }

  function cancelTask(task: TaskView, reason?: string) {
    return runManagementAction(() => careTasksApi.cancel(task.id, reason || undefined), '已取消', '取消失败')
  }

  function reopenTask(task: TaskView) {
    return runManagementAction(() => careTasksApi.reopen(task.id), '已重开为待执行', '重开失败')
  }

  function reassignTask(task: TaskView, assigneeId: number) {
    if (!canManage.value) return Promise.resolve(false)
    if (!Number.isInteger(assigneeId) || assigneeId <= 0) {
      toast.error('请输入有效的护理员 ID')
      return Promise.resolve(false)
    }
    return runManagementAction(() => careTasksApi.reassign(task.id, assigneeId), '已改派', '改派失败')
  }

  onMounted(async () => {
    await load()
    if (canManage.value) caregivers.value = await residentsApi.caregivers().catch(() => [])
  })

  onScopeDispose(requestGuard.invalidate)

  return {
    query,
    tasks,
    total,
    loading,
    errorText,
    caregivers,
    actionPending,
    canManage,
    dayStats,
    completionPct,
    pageCount,
    hasMoreTasks,
    load,
    resetAndLoad,
    setPage,
    cancelTask,
    reopenTask,
    reassignTask
  }
}
