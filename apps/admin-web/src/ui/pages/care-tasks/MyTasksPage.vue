<script setup lang="ts">
import { useMyTasks } from '@/features/care-tasks/composables/useMyTasks'
import { taskTarget } from '@/features/care-tasks/composables/careTaskText'
import { formatTime } from '@/shared/types'
import { taskStatus } from '@/shared/constants/status'
import UiIcon from '@/ui/components/UiIcon.vue'
import UiStatus from '@/ui/components/UiStatus.vue'
import TaskExecutionModal from './components/TaskExecutionModal.vue'
import TaskRecordsDrawer from './components/TaskRecordsDrawer.vue'
const {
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
} = useMyTasks()
</script>
<template>
  <div class="page-stack">
    <header class="page-heading">
      <div>
        <h1>我的护理任务</h1>
        <p>按时段查看、执行并记录本人护理任务。</p>
      </div>
      <button class="btn" :disabled="loading" @click="load"><UiIcon name="refresh" />刷新</button>
    </header>
    <section class="task-day-panel panel">
      <div>
        <h2>{{ query.date }} 任务概况</h2>
        <p class="muted">{{ statsScope }}接口共 {{ listTotal }} 项 · 当前加载 {{ tasks.length }} 项</p>
      </div>
      <div class="task-counts">
        <div>
          <strong>{{ mineStats.todo }}</strong><span>待执行</span>
        </div>
        <div>
          <strong>{{ mineStats.doing }}</strong><span>执行中</span>
        </div>
        <div>
          <strong>{{ mineStats.done }}</strong><span>已完成</span>
        </div>
      </div>
      <div class="day-progress">
        <strong>{{ progressPct }}<small>%</small></strong>
        <div
          role="progressbar"
          :aria-label="`${statsScope}完成进度`"
          :aria-valuenow="progressPct"
          aria-valuemin="0"
          aria-valuemax="100"
        >
          <span :style="{ width: progressPct + '%' }"></span>
        </div>
        <span class="muted">{{ statsScope }}完成率</span>
      </div>
    </section>
    <div class="toolbar">
      <label class="field"><span>任务日期</span><input v-model="query.date" type="date" @change="load" /></label
      ><label class="field"
        ><span>任务状态</span
        ><select v-model="query.status" aria-label="我的任务状态" @change="load">
          <option value="">全部任务</option>
          <option v-for="(value, key) in taskStatus" :key="key" :value="key">{{ value.label }}</option>
        </select></label
      >
      <p v-if="hasMoreTasks" class="muted">当前显示前 100 项，请按状态缩小范围。</p>
    </div>
    <div v-if="errorText" class="error-state" role="alert">
      {{ errorText }}<button class="btn small" @click="load">重新加载</button>
    </div>
    <div v-else-if="loading && !tasks.length" class="panel empty-state">正在整理护理任务…</div>
    <div v-else-if="!tasks.length" class="panel empty-state">
      <UiIcon name="check-circle" :size="40" />
      <h3>当前没有护理任务</h3>
      <p>试试切换日期或状态。</p>
    </div>
    <div v-else class="timeline">
      <section v-for="[time, items] in groups" :key="time" class="time-block">
        <div class="time-label">
          <span>{{ formatTime(time) }}</span><i></i>
        </div>
        <div class="time-tasks">
          <article v-for="task in items" :key="task.id" class="task-card panel">
            <div class="avatar">{{ task.residentName?.slice(-2) || '护' }}</div>
            <div class="task-info">
              <h3>{{ task.careItemName }}</h3>
              <p>
                <RouterLink :to="`/residents/${task.residentId}`">{{ task.residentName }}</RouterLink><span>·</span
                >{{ formatTime(task.windowStart) }} — {{ formatTime(task.windowEnd) }}
              </p>
            </div>
            <UiStatus :value="task.status" :map="taskStatus" />
            <div class="task-actions">
              <button class="btn small" @click="openDetail(task)">执行记录</button
              ><button
                v-if="canExecute(task) && ['PENDING', 'IN_PROGRESS'].includes(task.status)"
                class="btn primary small"
                :aria-label="`执行：${taskTarget(task)}`"
                @click="openAction(task)"
              >
                {{ task.status === 'IN_PROGRESS' ? '填写结果' : '执行任务' }}<UiIcon name="arrow-up-right" :size="16" />
              </button>
            </div>
          </article>
        </div>
      </section>
    </div>
    <TaskExecutionModal
      :open="actionVisible"
      :task="actionTask"
      @close="closeAction"
      @started="updateStartedTask"
      @done="finishAction"
    />
    <TaskRecordsDrawer
      :open="detailVisible"
      :detail="detail"
      :loading="detailLoading"
      :error="detailError"
      @close="closeDetail"
      @retry="retryDetail"
    />
  </div>
</template>
<style scoped>
.page-stack {
  gap: 16px;
}
.task-day-panel {
  display: flex;
  align-items: center;
  gap: 24px;
  background: linear-gradient(115deg, var(--ui-mist), var(--ui-surface) 72%);
  padding: 16px 20px;
}
.task-day-panel h2 {
  font-size: 15px;
  font-weight: 700;
  margin: 0 0 8px;
}
.task-day-panel p {
  font-size: 13px;
  margin: 0;
}
.task-counts {
  display: flex;
  gap: 24px;
  margin-left: auto;
}
.task-counts > div {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.task-counts strong {
  font-size: 26px;
  font-weight: 700;
}
.task-counts span {
  font-size: 12px;
  color: var(--ui-muted);
}
.day-progress {
  width: 150px;
  border-left: 1px solid var(--ui-border);
  padding-left: 20px;
  flex: none;
}
.day-progress > strong {
  font-size: 24px;
  font-weight: 700;
}
.day-progress small {
  font-size: 15px;
}
.day-progress [role='progressbar'] {
  height: 7px;
  background: var(--ui-border);
  border-radius: 5px;
  margin: 7px 0;
}
.day-progress [role='progressbar'] span {
  display: block;
  height: 100%;
  background: var(--ui-blue);
  border-radius: 5px;
}
.day-progress > .muted {
  font-size: 12px;
}
.time-block {
  display: flex;
  gap: 16px;
}
.time-label {
  width: 64px;
  flex: none;
  padding-top: 19px;
  display: flex;
  gap: 12px;
  align-items: baseline;
  font-size: 15px;
}
.time-label i {
  height: 8px;
  width: 8px;
  border-radius: 50%;
  background: var(--ui-glass);
}
.time-tasks {
  flex: 1;
  min-width: 0;
  border-left: 1px solid var(--ui-border);
  padding: 0 0 16px 18px;
  display: grid;
  gap: 12px;
}
.task-card {
  display: flex;
  align-items: center;
  gap: 18px;
  padding: 14px 18px;
}
.task-info {
  flex: 1;
}
.task-info h3 {
  font-size: 16px;
  margin: 0 0 6px;
  font-weight: 700;
}
.task-info p {
  display: flex;
  gap: 12px;
  font-size: 12px;
  color: var(--ui-muted);
  margin: 0;
}
.task-info a {
  color: var(--ui-blue);
  text-decoration: none;
}
.task-actions {
  display: flex;
  gap: 8px;
  margin-left: 16px;
}
@media (max-width: 1100px) {
  .task-day-panel {
    flex-wrap: wrap;
  }
  .day-progress {
    display: none;
  }
  .task-card {
    flex-wrap: wrap;
  }
  .task-actions {
    margin-left: auto;
  }
}
@media (max-width: 650px) {
  .task-counts {
    margin: 0;
  }
  .time-label {
    width: 48px;
  }
  .time-block {
    gap: 8px;
  }
  .time-tasks {
    padding-left: 12px;
  }
  .task-card {
    padding: 14px;
  }
  .task-info p {
    flex-wrap: wrap;
  }
  .task-card > .avatar {
    display: none;
  }
}
</style>
