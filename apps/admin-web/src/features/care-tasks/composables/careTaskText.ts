import type { TaskView } from '@/shared/api/careTasks'

export function taskTarget(task: TaskView): string {
  return `${task.residentName ?? '未命名老人'} 的 ${task.careItemName ?? '护理'} 任务`
}
