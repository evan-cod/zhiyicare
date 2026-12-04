<script setup lang="ts">
import type { TaskView } from '@/shared/api/careTasks'
import { useTaskExecution } from '@/features/care-tasks/composables/useTaskExecution'
import { formatTime } from '@/shared/types'
import UiModal from '@/ui/components/UiModal.vue'
import UiStatus from '@/ui/components/UiStatus.vue'
import { taskStatus } from '@/shared/constants/status'
const props = defineProps<{ open: boolean; task: TaskView | null }>()
const emit = defineEmits<{ close: []; started: [task: TaskView]; done: [] }>()
const { result, note, submitting, errorText, currentTask, submit } = useTaskExecution({
  task: () => props.task,
  open: () => props.open,
  onStarted: (task) => emit('started', task),
  onDone: () => emit('done')
})
</script>
<template>
  <UiModal :open="open" title="记录护理结果" width="580px" @close="!submitting && emit('close')">
    <div v-if="task" class="execution-summary">
      <div class="avatar">{{ task.residentName?.slice(-2) || '护' }}</div>
      <div>
        <h3>{{ task.residentName }} · {{ task.careItemName }}</h3>
        <p class="muted">{{ formatTime(task.windowStart) }} — {{ formatTime(task.windowEnd) }}</p>
      </div>
      <UiStatus :value="currentTask?.status" :map="taskStatus" />
    </div>
    <p v-if="currentTask?.status === 'IN_PROGRESS'" class="started-note">任务已开始，请记录本次执行情况。</p>
    <form class="page-stack" @submit.prevent="submit">
      <fieldset class="result-options">
        <legend>执行结果</legend>
        <label
          v-for="option in [
            { value: 'NORMAL', label: '正常完成' },
            { value: 'ABNORMAL', label: '发现异常' },
            { value: 'NEEDS_FOLLOW_UP', label: '需要跟进' }
          ]"
          :key="option.value"
          :class="{ selected: result === option.value }"
          ><input v-model="result" type="radio" :value="option.value" :disabled="submitting" />{{ option.label }}</label
        >
      </fieldset>
      <label class="field"
        >执行说明<textarea
          v-model="note"
          rows="4"
          maxlength="500"
          :disabled="submitting"
          placeholder="记录观察情况、护理过程及需要交接的事项"
        ></textarea>
      </label>
      <p v-if="errorText" class="error-state" role="alert">{{ errorText }}</p>
      <div class="modal-actions">
        <button type="button" class="btn" :disabled="submitting" @click="emit('close')">暂不提交</button
        ><button class="btn primary" :disabled="submitting">{{ submitting ? '提交中…' : '提交完成' }}</button>
      </div>
    </form>
  </UiModal>
</template>
<style scoped>
.execution-summary {
  display: flex;
  gap: 14px;
  align-items: center;
  padding: 0 0 16px;
}
.execution-summary h3 {
  margin: 0 0 6px;
  font-size: 17px;
}
.execution-summary p {
  margin: 0;
}
.execution-summary > span:last-child {
  margin-left: auto;
}
.started-note {
  background: var(--ui-mist);
  padding: 12px 14px;
  border-radius: 14px;
}
.result-options {
  border: 0;
  padding: 0;
  margin: 0;
  display: flex;
  gap: 10px;
  flex-wrap: wrap;
}
.result-options legend {
  margin-bottom: 12px;
}
.result-options label {
  display: flex;
  gap: 8px;
  align-items: center;
  border: 1px solid var(--ui-border);
  border-radius: 14px;
  padding: 10px 14px;
  cursor: pointer;
}
.result-options label.selected {
  background: var(--ui-mist);
  border-color: var(--ui-glass);
}
.modal-actions {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
}
</style>
