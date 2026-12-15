<script setup lang="ts">
import { revealListStart } from '@/ui/composables/interaction'
const props = defineProps<{ overdue?: boolean }>()

import { computed, onScopeDispose, ref } from 'vue'
import { useCareTasks } from '@/features/care-tasks/composables/useCareTasks'
import { taskTarget } from '@/features/care-tasks/composables/careTaskText'
import { careTasksApi, type TaskView, type TaskDetail } from '@/shared/api/careTasks'
import { taskStatus } from '@/shared/constants/status'
import { formatTime } from '@/shared/types'
import { toast } from '@/ui/composables/toast'
import UiIcon from '@/ui/components/UiIcon.vue'
import UiModal from '@/ui/components/UiModal.vue'
import UiStatus from '@/ui/components/UiStatus.vue'
import TaskRecordsDrawer from './components/TaskRecordsDrawer.vue'
const {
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
  load,
  resetAndLoad,
  setPage,
  cancelTask,
  reopenTask,
  reassignTask
} = useCareTasks(props.overdue)
const search = ref('')
const visibleTasks = computed(() =>
  tasks.value.filter((t) => `${t.residentName} ${t.careItemName} ${t.assigneeName}`.includes(search.value.trim()))
)
const modal = ref<'cancel' | 'reassign' | 'correct' | ''>(''),
  selected = ref<TaskView | null>(null),
  reason = ref(''),
  assignee = ref<number>(),
  result = ref('NORMAL'),
  localError = ref(''),
  correcting = ref(false)
const detailOpen = ref(false),
  detail = ref<TaskDetail | null>(null),
  detailLoading = ref(false),
  detailError = ref('')
let detailRequest = 0
let detailTask: TaskView | null = null
function openAction(task: TaskView, action: 'cancel' | 'reassign' | 'correct') {
  selected.value = task
  modal.value = action
  reason.value = ''
  assignee.value = undefined
  result.value = 'NORMAL'
  localError.value = ''
}
async function submitAction() {
  if (!selected.value || !canManage.value || actionPending.value || correcting.value) return
  localError.value = ''
  let ok = false
  if (modal.value === 'cancel') ok = await cancelTask(selected.value, reason.value)
  else if (modal.value === 'reassign') ok = await reassignTask(selected.value, Number(assignee.value))
  else {
    if (!reason.value.trim()) {
      localError.value = '请填写更正说明'
      return
    }
    correcting.value = true
    try {
      await careTasksApi.correct(selected.value.id, result.value, reason.value.trim())
      toast.success('更正记录已保存')
      ok = true
      void load()
    } catch (error: any) {
      localError.value = error?.message || '更正失败，请重试'
    } finally {
      correcting.value = false
    }
  }
  if (ok) modal.value = ''
}
async function openDetail(task: TaskView) {
  detailTask = task
  const request = ++detailRequest
  detailOpen.value = true
  detailLoading.value = true
  detailError.value = ''
  detail.value = null
  try {
    const data = await careTasksApi.detail(task.id)
    if (request === detailRequest) detail.value = data
  } catch (error: any) {
    if (request === detailRequest) detailError.value = error?.message || '记录加载失败'
  } finally {
    if (request === detailRequest) detailLoading.value = false
  }
}
function closeDetail() {
  detailRequest++
  detailOpen.value = false
  detail.value = null
}
onScopeDispose(() => {
  detailRequest++
})
</script>
<template>
  <div class="page-stack">
    <header class="page-heading">
      <div>
        <h1>护理任务</h1>
        <p>{{ canManage ? '查看护理进度，调整任务分配与执行记录。' : '查看本人当日任务与执行状态' }}</p>
      </div>
      <div class="toolbar">
        <RouterLink class="btn" :to="query.overdue ? '/care-tasks' : '/care-tasks?overdue=true'"
          ><UiIcon name="clock" :size="17" />{{ query.overdue ? '返回按日查看' : '跨日逾期' }}</RouterLink
        >
        <button class="btn" :disabled="loading" @click="load"><UiIcon name="refresh" />刷新</button
        ><RouterLink v-if="canManage" class="btn primary" to="/care-plans"
          >从计划生成任务<UiIcon name="arrow-up-right"
        /></RouterLink>
      </div>
    </header>
    <div class="task-metrics">
      <article class="task-metric">
        <span>已加载任务</span><strong>{{ dayStats.total }}<small>项</small></strong
        ><UiIcon name="clipboard" />
      </article>
      <article class="task-metric">
        <span>等待执行</span><strong>{{ dayStats.pending }}<small>项</small></strong
        ><UiIcon name="clock" />
      </article>
      <article class="task-metric">
        <span>正在进行</span><strong>{{ dayStats.inProgress }}<small>项</small></strong
        ><UiIcon name="pulse" />
      </article>
      <article class="task-metric completion">
        <span>当前列表完成率</span><strong>{{ completionPct }}<small>%</small></strong>
        <div
          class="mini-progress"
          role="progressbar"
          aria-label="当前列表完成率"
          :aria-valuenow="completionPct"
          aria-valuemin="0"
          aria-valuemax="100"
        >
          <span :style="{ width: completionPct + '%' }"></span>
        </div>
      </article>
    </div>
    <section class="panel task-register">
      <div class="panel-head">
        <div>
          <h2>{{ query.overdue ? '逾期未完成' : '护理安排' }}</h2>
          <p class="muted">共 {{ total }} 项 · 本页 {{ tasks.length }} 项</p>
        </div>
        <div class="toolbar">
          <label class="search-field"
            ><UiIcon name="search" :size="18" /><input
              v-model="search"
              aria-label="搜索当前页任务"
              placeholder="搜索当前页" /></label
          ><input
            v-if="!query.overdue"
            v-model="query.date"
            type="date"
            aria-label="任务日期"
            @change="resetAndLoad"
          /><select v-model="query.status" aria-label="任务状态" @change="resetAndLoad">
            <option value="">全部状态</option>
            <option
              v-for="(item, key) in query.overdue
                ? { PENDING: taskStatus.PENDING, IN_PROGRESS: taskStatus.IN_PROGRESS }
                : taskStatus"
              :key="key"
              :value="key"
            >
              {{ item.label }}
            </option>
          </select>
        </div>
      </div>
      <div v-if="errorText" class="error-state" role="alert">
        {{ errorText }}<button class="btn small" @click="load">重新加载</button>
      </div>
      <div v-else-if="loading && !tasks.length" class="empty-state" role="status" aria-busy="true">
        正在加载护理安排…
      </div>
      <div v-else-if="!visibleTasks.length" class="empty-state">
        <UiIcon name="clipboard" :size="38" />
        <h3>没有符合条件的任务</h3>
        <p>调整日期、状态或搜索内容后重试。</p>
      </div>
      <div v-else class="table-wrap" :aria-busy="loading" :inert="loading">
        <table>
          <thead>
            <tr>
              <th>老人 / 护理项目</th>
              <th>执行时段</th>
              <th>负责护理员</th>
              <th>状态</th>
              <th class="action-th">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="task in visibleTasks" :key="task.id">
              <td>
                <div class="task-person">
                  <span class="avatar">{{ task.residentName?.slice(-2) || '护' }}</span>
                  <div>
                    <RouterLink :to="`/residents/${task.residentId}`">{{ task.residentName }}</RouterLink><small>{{
                      task.careItemName
                    }}</small>
                  </div>
                </div>
              </td>
              <td>
                <div v-if="query.overdue" class="muted">{{ task.windowStart.slice(0, 10) }}</div>
                {{ formatTime(task.windowStart) }} — {{ formatTime(task.windowEnd) }}
              </td>
              <td>{{ task.assigneeName || '未分配' }}</td>
              <td><UiStatus :value="task.status" :map="taskStatus" /></td>
              <td>
                <div class="row-actions">
                  <button class="text-button" @click="openDetail(task)">记录</button
                  ><template v-if="canManage"
                    ><button
                      v-if="['PENDING', 'IN_PROGRESS'].includes(task.status)"
                      class="text-button"
                      :aria-label="`取消 ${taskTarget(task)}`"
                      :disabled="actionPending || correcting"
                      @click="openAction(task, 'cancel')"
                    >
                      取消</button
                    ><button
                      v-if="task.status === 'CANCELLED'"
                      class="text-button"
                      :aria-label="`重开 ${taskTarget(task)}`"
                      :disabled="actionPending || correcting"
                      @click="reopenTask(task)"
                    >
                      重开</button
                    ><button
                      v-if="task.status !== 'COMPLETED'"
                      class="text-button"
                      :aria-label="`改派 ${taskTarget(task)}`"
                      :disabled="actionPending || correcting"
                      @click="openAction(task, 'reassign')"
                    >
                      改派</button
                    ><button
                      v-if="task.status === 'COMPLETED'"
                      class="text-button"
                      :aria-label="`更正 ${taskTarget(task)}`"
                      @click="openAction(task, 'correct')"
                    >
                      更正
                    </button></template
                  >
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <footer class="pagination" @click="revealListStart">
        <span class="muted">第 {{ query.page }} / {{ pageCount }} 页</span
        ><button class="btn small" :disabled="query.page <= 1 || loading" @click="setPage(query.page - 1)">
          上一页</button
        ><button class="btn small" :disabled="query.page >= pageCount || loading" @click="setPage(query.page + 1)">
          下一页
        </button>
      </footer>
    </section>
    <UiModal
      :open="!!modal"
      :busy="actionPending || correcting"
      :title="modal === 'cancel' ? '取消护理任务' : modal === 'reassign' ? '改派护理员' : '更正执行记录'"
      @close="!actionPending && !correcting && (modal = '')"
      ><p v-if="selected" class="action-context">{{ selected.residentName }} · {{ selected.careItemName }}</p>
      <form class="page-stack" @submit.prevent="submitAction">
        <label v-if="modal === 'reassign'" class="field"
          >负责护理员<select v-model="assignee" aria-label="改派护理员">
            <option :value="undefined">请选择护理员</option>
            <option
              v-for="person in caregivers.filter((c) => c.id !== selected?.assigneeId)"
              :key="person.id"
              :value="person.id"
            >
              {{ person.displayName }}
            </option></select
          ><small class="muted">请选择已分配给该老人的护理员。</small></label
        ><template v-else
          ><label v-if="modal === 'correct'" class="field"
            >更正后的执行结果<select v-model="result">
              <option value="NORMAL">正常完成</option>
              <option value="ABNORMAL">发现异常</option>
              <option value="NEEDS_FOLLOW_UP">需要跟进</option>
            </select></label
          ><label class="field"
            >{{ modal === 'cancel' ? '取消原因' : '更正说明'
            }}<textarea
              v-model="reason"
              :aria-label="modal === 'cancel' ? '任务取消原因' : '任务更正说明'"
              rows="4"
              maxlength="500"
              :placeholder="modal === 'cancel' ? '说明任务取消的原因' : '记录更正原因，原始记录仍会保留'"
            ></textarea></label
        ></template>
        <p v-if="localError" class="error-state" role="alert">{{ localError }}</p>
        <div class="modal-actions">
          <button type="button" class="btn" :disabled="actionPending || correcting" @click="modal = ''">返回</button
          ><button class="btn primary" :disabled="actionPending || correcting">
            {{ modal === 'cancel' ? '确认取消' : modal === 'reassign' ? '确认改派' : '保存更正' }}
          </button>
        </div>
      </form></UiModal
    >
    <TaskRecordsDrawer
      :open="detailOpen"
      :detail="detail"
      :loading="detailLoading"
      :error="detailError"
      @close="closeDetail"
      @retry="detailTask && openDetail(detailTask)"
    />
  </div>
</template>
<style scoped>
.page-stack {
  gap: 16px;
}
.task-metrics {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 16px;
}
.task-metric {
  border-radius: var(--ui-radius);
  background: var(--ui-surface);
  padding: 16px 18px;
  position: relative;
  display: grid;
  gap: 8px;
}
.task-metric:nth-child(1) {
  background: var(--ui-mist);
}
.task-metric:nth-child(2) {
  background: var(--ui-cream);
}
.task-metric > span {
  font-size: 13px;
  color: var(--ui-muted);
}
.task-metric strong {
  font-weight: 700;
  font-size: 28px;
}
.task-metric small {
  font-size: 13px;
  margin-left: 7px;
  color: var(--ui-muted);
}
.task-metric > svg {
  position: absolute;
  right: 18px;
  top: 16px;
  color: var(--ui-blue);
}
.mini-progress {
  position: absolute;
  bottom: 23px;
  right: 18px;
  width: 40%;
  height: 7px;
  background: var(--ui-border);
  border-radius: 10px;
  overflow: hidden;
}
.mini-progress span {
  display: block;
  background: var(--ui-glass);
  height: 100%;
}
.task-register {
  padding: 0;
  overflow: hidden;
}
.task-register .panel-head {
  padding: 16px 20px;
}
.task-register .table-wrap {
  padding: 0 20px;
}
.task-register table {
  min-width: 720px;
}
.panel-head h2 {
  margin: 0;
  font-size: 18px;
  font-weight: 700;
}
.panel-head p {
  margin: 6px 0 0;
  font-size: 12px;
}
.task-person {
  display: flex;
  gap: 13px;
  align-items: center;
}
.task-person a {
  color: var(--ui-blue);
  text-decoration: none;
}
.task-person small {
  display: block;
  color: var(--ui-muted);
  font-size: 12px;
  margin-top: 7px;
}
.row-actions {
  display: flex;
  justify-content: flex-end;
  gap: 14px;
}
.text-button {
  border: 0;
  background: none;
  color: var(--ui-blue);
  padding: 6px 0;
  font-size: 13px;
  cursor: pointer;
}
.action-th {
  text-align: right;
}
.search-field {
  display: flex;
  align-items: center;
  gap: 8px;
  max-width: 175px;
}
.search-field input {
  min-width: 0;
  width: 100%;
  border: 0;
  background: transparent;
}
.pagination {
  padding: 14px 20px;
  border-top: 1px solid var(--ui-border);
}
.action-context {
  padding: 16px;
  background: var(--ui-mist);
  border-radius: 14px;
  margin: 0 0 16px;
}
.modal-actions {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
}
@media (max-width: 1000px) {
  .task-metrics {
    grid-template-columns: repeat(2, 1fr);
  }
  .panel-head {
    flex-wrap: wrap;
  }
}
@media (max-width: 600px) {
  .task-metric {
    padding: 18px;
  }
  .task-metric strong {
    font-size: 28px;
  }
  .mini-progress {
    position: static;
    width: 100%;
    height: 5px;
  }
}
</style>
