<script setup lang="ts">
import type { TaskDetail } from '@/shared/api/careTasks'
import { formatDateTime } from '@/shared/types'
import UiDrawer from '@/ui/components/UiDrawer.vue'
import UiStatus from '@/ui/components/UiStatus.vue'
import { taskStatus } from '@/shared/constants/status'
defineProps<{ open: boolean; detail: TaskDetail | null; loading: boolean; error: string }>()
const emit = defineEmits<{ close: []; retry: [] }>()
const results: Record<string, string> = { NORMAL: '正常完成', ABNORMAL: '发现异常', NEEDS_FOLLOW_UP: '需要跟进' }
const actions: Record<string, string> = {
  START: '开始任务',
  COMPLETE: '完成任务',
  CANCEL: '取消任务',
  REOPEN: '重新开启',
  REASSIGN: '改派护理员',
  CORRECTION: '更正记录'
}
</script>
<template>
  <UiDrawer :open="open" title="任务执行记录" @close="emit('close')">
    <div v-if="loading" class="empty-state" role="status" aria-busy="true">正在加载记录…</div>
    <div v-else-if="error" class="error-state" role="alert">
      {{ error }}<button class="btn small" @click="emit('retry')">重试</button>
    </div>
    <template v-else-if="detail"
      ><div class="record-title">
        <span class="record-resident">{{ detail.task.residentName }}</span>
        <h2>{{ detail.task.careItemName }}</h2>
        <UiStatus :value="detail.task.status" :map="taskStatus" />
      </div>
      <div v-if="!detail.records.length" class="empty-state">暂无执行记录</div>
      <ol v-else class="record-list">
        <li v-for="record in detail.records" :key="record.id">
          <div class="record-dot"></div>
          <div>
            <strong>{{ actions[record.action] || record.action }}</strong><span class="record-code">{{
              record.action
            }}</span>
            <p>
              {{ record.operatorName }} <span class="muted">· {{ formatDateTime(record.occurredAt) }}</span>
            </p>
            <p v-if="record.result">{{ results[record.result] || record.result }}</p>
            <p v-if="record.note" class="note">{{ record.note }}</p>
          </div>
        </li>
      </ol></template
    >
  </UiDrawer>
</template>
<style scoped>
.record-resident {
  font-size: 13px;
  color: var(--ui-muted);
}
.record-title {
  padding-bottom: 18px;
  border-bottom: 1px solid var(--ui-border);
}
.record-title h2 {
  font-size: 20px;
  margin: 8px 0 12px;
}
.record-list {
  list-style: none;
  padding: 16px 0;
  margin: 0;
}
.record-list li {
  display: flex;
  gap: 18px;
  position: relative;
  padding: 0 0 18px;
}
.record-list li:not(:last-child):before {
  content: '';
  position: absolute;
  width: 1px;
  background: var(--ui-border);
  left: 5px;
  top: 15px;
  bottom: 0;
}
.record-dot {
  width: 11px;
  height: 11px;
  border-radius: 50%;
  background: var(--ui-blue);
  flex: none;
  margin-top: 5px;
}
.record-list p {
  font-size: 13px;
  margin: 10px 0;
}
.record-code {
  margin-left: 8px;
  font-size: 12px;
  color: var(--ui-muted);
}
.note {
  background: var(--ui-cream);
  padding: 14px;
  border-radius: 12px;
  white-space: pre-wrap;
}
</style>
