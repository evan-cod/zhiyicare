import { ref, watch } from 'vue'
import { careTasksApi, type TaskView } from '@/shared/api/careTasks'
import { toast } from '@/ui/composables/toast'

export type ExecutionResult = 'NORMAL' | 'ABNORMAL' | 'NEEDS_FOLLOW_UP'

interface TaskExecutionOptions {
  task: () => TaskView | null
  open: () => boolean
  onStarted: (task: TaskView) => void
  onDone: () => void
}

/** 待执行任务先开始再完成；若第二步失败，保留服务端返回的执行中任务和表单供重试。 */
export function useTaskExecution(options: TaskExecutionOptions) {
  const result = ref<ExecutionResult>('NORMAL')
  const note = ref('')
  const submitting = ref(false)
  const errorText = ref('')
  const currentTask = ref<TaskView | null>(options.task())

  watch(options.task, (task) => {
    currentTask.value = task
  })

  watch(
    options.open,
    (open) => {
      if (!open) return
      currentTask.value = options.task()
      result.value = 'NORMAL'
      note.value = ''
      errorText.value = ''
    },
    { immediate: true }
  )

  async function submit() {
    const task = currentTask.value
    if (!task || submitting.value) return
    submitting.value = true
    errorText.value = ''
    try {
      if (task.status === 'PENDING') {
        const started = await careTasksApi.start(task.id)
        currentTask.value = started
        options.onStarted(started)
      }
      if (currentTask.value?.status !== 'COMPLETED') {
        currentTask.value = await careTasksApi.complete(task.id, result.value, note.value || undefined)
      }
      toast.success('任务已完成')
      options.onDone()
    } catch (error: any) {
      errorText.value = error?.message ?? '提交失败'
      toast.error(errorText.value)
    } finally {
      submitting.value = false
    }
  }

  return { result, note, submitting, errorText, currentTask, submit }
}
