<script setup lang="ts">
import TaskTrend from './TaskTrend.vue'
import OverviewDistribution from './OverviewDistribution.vue'
import { useAuthStore } from '@/stores/auth'
import { useDashboard } from '@/features/dashboard/composables/useDashboard'
import { taskStatus } from '@/shared/constants/status'
import { formatTime, formatDateTime } from '@/shared/types'
import UiIcon from '@/ui/components/UiIcon.vue'
import UiStatus from '@/ui/components/UiStatus.vue'
import UiDrawer from '@/ui/components/UiDrawer.vue'
const auth = useAuthStore()
const {
  overview,
  charts,
  loading,
  errorText,
  completionRate,
  bedRate,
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
} = useDashboard()
const tasksMeta = (value: number | undefined) => value ?? '—'
function clearTaskFilters() {
  taskStatusFilter.value = ''
  taskSearch.value = ''
}
</script>
<template>
  <div class="page-stack dashboard">
    <div class="page-heading dashboard-heading">
      <div>
        <h1>首页概览</h1>
      </div>
      <div class="dashboard-heading-actions">
        <RouterLink
          v-if="auth.isSupervisor && overview?.overdueTasks"
          :to="taskPath + '?overdue=true'"
          class="btn small"
          >逾期任务 {{ overview.overdueTasks }}</RouterLink
        >
        <RouterLink
          v-if="auth.can('report:review') && overview?.pendingReviews"
          to="/reports?review=PENDING"
          class="btn small"
          >待审核报告 {{ overview.pendingReviews }}</RouterLink
        >
        <button class="btn icon-btn" aria-label="刷新工作台" :disabled="loading" @click="load">
          <UiIcon name="refresh" :size="18" />
        </button>
      </div>
    </div>
    <div v-if="errorText" class="error-state" role="alert">
      {{ errorText }}<button class="btn small" @click="load">重试</button>
    </div>
    <section class="summary-grid" aria-label="今日概览">
      <RouterLink to="/residents" class="summary-card residents-summary"
        ><div class="summary-top">
          <span class="summary-icon"><UiIcon name="users" /></span><span>在册老人</span
          ><UiIcon class="card-arrow" name="arrow-up-right" :size="19" />
        </div>
        <div class="summary-value ui-value" :key="tasksMeta(overview?.activeResidents)">
          {{ tasksMeta(overview?.activeResidents) }}<small>位</small>
        </div>
        <div class="summary-foot">共 {{ overview?.totalResidents ?? '—' }} 份老人档案</div>
      </RouterLink>
      <RouterLink v-if="!auth.isSupervisor" :to="taskPath + '?overdue=true'" class="summary-card beds-summary"
        ><div class="summary-top">
          <span class="summary-icon"><UiIcon name="clock" /></span><span>逾期任务</span
          ><UiIcon class="card-arrow" name="arrow-up-right" :size="19" />
        </div>
        <div class="summary-value ui-value" :key="tasksMeta(overview?.overdueTasks)">
          {{ tasksMeta(overview?.overdueTasks) }}<small>项</small>
        </div>
        <div class="summary-foot">当前负责且尚未完成</div></RouterLink
      >
      <RouterLink v-else to="/beds" class="summary-card beds-summary"
        ><div class="summary-top">
          <span class="summary-icon"><UiIcon name="bed" /></span><span>床位入住</span
          ><UiIcon class="card-arrow" name="arrow-up-right" :size="19" />
        </div>
        <div class="summary-value ui-value" :key="tasksMeta(overview?.occupiedBeds)">
          {{ tasksMeta(overview?.occupiedBeds) }}<small>/ {{ overview?.totalBeds ?? '—' }} 床</small>
        </div>
        <div class="summary-foot">
          入住率 {{ overview ? bedRate : '—' }}%<span>{{ overview?.freeBeds ?? '—' }} 床空闲</span>
        </div>
        <div class="mini-progress"><span :style="{ width: `${bedRate}%` }"></span></div
      ></RouterLink>
      <RouterLink :to="taskPath" class="summary-card tasks-summary"
        ><div class="summary-top">
          <span class="summary-icon"><UiIcon name="clipboard" /></span><span>今日护理任务</span
          ><UiIcon class="card-arrow" name="arrow-up-right" :size="19" />
        </div>
        <div class="summary-value ui-value" :key="tasksMeta(overview?.todayTotalTasks)">
          {{ tasksMeta(overview?.todayTotalTasks) }}<small>项</small>
        </div>
        <div class="summary-foot">
          {{ overview?.todayPendingTasks ?? '—' }} 项待执行<span
            >{{ overview?.todayInProgressTasks ?? '—' }} 项执行中</span
          >
        </div></RouterLink
      >
      <RouterLink :to="taskPath" class="summary-card completed-summary"
        ><div class="summary-top">
          <span class="summary-icon"><UiIcon name="check-circle" /></span><span>今日完成率</span
          ><UiIcon class="card-arrow" name="arrow-up-right" :size="19" />
        </div>
        <div class="summary-value ui-value" :key="overview ? completionRate : '—'">
          {{ overview ? completionRate : '—' }}<small>%</small>
        </div>
        <div class="summary-foot">已完成 {{ overview?.todayCompletedTasks ?? '—' }} 项</div></RouterLink
      >
    </section>
    <section class="analytics-grid">
      <TaskTrend :points="charts?.taskTrend" :loading="loading" />
      <OverviewDistribution
        v-model:filter="taskStatusFilter"
        :supervisor="auth.isSupervisor"
        :overview="overview"
        :buildings="auth.isSupervisor ? charts?.bedUsage : undefined"
      />
    </section>
    <section class="panel today-panel">
      <header class="panel-head">
        <div class="today-title">
          <h2>今日护理安排</h2>
          <span class="badge">{{ overview?.todayTotalTasks ?? '—' }} 项任务</span>
        </div>
        <div class="toolbar">
          <label class="task-search"
            ><UiIcon name="search" :size="16" /><input
              v-model="taskSearch"
              aria-label="搜索当前五条任务"
              placeholder="搜索当前任务…" /></label
          ><select v-model="taskStatusFilter" aria-label="筛选任务状态">
            <option value="">全部状态</option>
            <option v-for="(meta, key) in taskStatus" :key="key" :value="key">{{ meta.label }}</option></select
          ><RouterLink :to="taskPath" class="btn small">查看全部<UiIcon name="arrow-up-right" :size="14" /></RouterLink>
        </div>
      </header>
      <div v-if="tasksError" role="alert" class="error-state">
        {{ tasksError }}<button class="btn small" @click="loadTasks">重试</button>
      </div>
      <div v-else-if="tasksLoading" class="empty-state" role="status" aria-busy="true">正在加载今日安排…</div>
      <div v-else-if="!visibleTasks.length" class="empty-state">
        <UiIcon name="calendar" :size="28" />
        <template v-if="taskStatusFilter || taskSearch">
          当前没有匹配的任务
          <button class="btn small" @click="clearTaskFilters">清除筛选</button>
        </template>
        <template v-else>今日暂无护理安排</template>
        <RouterLink v-if="auth.isSupervisor && !taskStatusFilter && !taskSearch" to="/care-plans" class="btn small"
          >前往护理计划<UiIcon name="arrow-right" :size="14"
        /></RouterLink>
      </div>
      <div v-else class="table-wrap">
        <table>
          <thead>
            <tr>
              <th>照护对象</th>
              <th>护理项目</th>
              <th>计划时间</th>
              <th>负责护理员</th>
              <th>当前状态</th>
              <th></th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="task in visibleTasks" :key="task.id">
              <td>
                <RouterLink :to="`/residents/${task.residentId}`" class="resident-cell"
                  ><span class="avatar">{{ task.residentName?.slice(0, 1) ?? '长' }}</span
                  ><span
                    >{{ task.residentName ?? `老人 ${task.residentId}`
                    }}<small v-if="canSeeBed">{{ bedLabels[task.residentId] ?? '—' }}</small></span
                  ></RouterLink
                >
              </td>
              <td>{{ task.careItemName }}</td>
              <td class="time-cell">
                {{ formatTime(task.windowStart) }}<span> — </span>{{ formatTime(task.windowEnd) }}
              </td>
              <td>{{ task.assigneeName || '待分配' }}</td>
              <td><UiStatus :value="task.status" :map="taskStatus" /></td>
              <td>
                <button
                  class="btn icon-btn small"
                  :aria-label="`查看${task.residentName}任务详情`"
                  @click="openDetail(task)"
                >
                  <UiIcon name="arrow-up-right" :size="16" />
                </button>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <div class="table-note">
        展示当前筛选下的前 5 项任务<span v-if="overview?.dataAsOf"
          >数据更新于 {{ formatDateTime(overview.dataAsOf) }}</span
        >
      </div>
    </section>
    <UiDrawer :open="detailVisible" title="护理任务详情" @close="closeDetail"
      ><div v-if="detailLoading" class="empty-state" role="status" aria-busy="true">正在加载…</div>
      <div v-else-if="detailError" class="error-state">{{ detailError }}</div>
      <div v-else-if="selectedDetail" class="page-stack">
        <div class="detail-task-heading">
          <span class="avatar">{{ selectedDetail.task.residentName?.slice(0, 1) }}</span>
          <div>
            <h2>{{ selectedDetail.task.residentName }}</h2>
            <p class="muted">{{ selectedDetail.task.careItemName }}</p>
          </div>
          <UiStatus :value="selectedDetail.task.status" :map="taskStatus" />
        </div>
        <p>
          计划时间：{{ formatDateTime(selectedDetail.task.windowStart) }} —
          {{ formatTime(selectedDetail.task.windowEnd) }}
        </p>
        <p>负责护理员：{{ selectedDetail.task.assigneeName || '待分配' }}</p>
        <h3>执行记录</h3>
        <div v-for="record in selectedDetail.records" :key="record.id" class="task-record">
          <strong>{{ record.operatorName }} · {{ record.action }}</strong
          ><small>{{ formatDateTime(record.occurredAt) }}</small>
          <p>{{ record.result }} {{ record.note }}</p>
        </div>
        <div v-if="!selectedDetail.records.length" class="empty-state">暂无执行记录</div>
        <RouterLink :to="taskPath" class="btn primary" @click="closeDetail"
          >前往任务工作台<UiIcon name="arrow-up-right" :size="16"
        /></RouterLink></div
    ></UiDrawer>
  </div>
</template>
<style scoped>
.dashboard {
  gap: 16px;
}
.dashboard-heading {
  margin: 0;
  min-height: 42px;
}
.dashboard-heading h1 {
  font-size: 26px;
  font-weight: 700;
}
.dashboard-heading-actions {
  display: flex;
  gap: 12px;
  align-items: center;
}
.summary-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
}
.summary-card {
  position: relative;
  border-radius: 14px;
  padding: 14px 16px;
  border: 1px solid #dce5ee;
  overflow: hidden;
  display: flex;
  flex-direction: column;
  box-shadow:
    inset 0 1px 0 #ffffff80,
    0 3px 10px #36536b05;
  transition:
    transform var(--ui-motion-base) var(--ui-ease-out),
    border-color var(--ui-motion-fast, 160ms) var(--ui-ease-out, cubic-bezier(0.22, 1, 0.36, 1)),
    box-shadow var(--ui-motion-fast, 160ms) var(--ui-ease-out, cubic-bezier(0.22, 1, 0.36, 1));
}
.summary-card:is(:hover, :focus-visible) {
  border-color: var(--ui-blue);
  box-shadow: 0 7px 18px #254e741a;
}
@media (prefers-reduced-motion: no-preference) {
  .summary-card:is(:hover, :focus-visible) {
    transform: translateY(-3px);
  }
  .summary-card:active {
    transform: translateY(0);
  }
  .summary-card:is(:hover, :focus-visible) .card-arrow {
    transform: translate(2px, -2px);
  }
  .summary-card:is(:hover, :focus-visible) .summary-icon {
    transform: scale(1.07);
    background: white;
  }
}
.residents-summary {
  background: #e2eef7;
}
.beds-summary {
  background: #e7edf8;
}
.tasks-summary {
  background: #f6f5ed;
}
.completed-summary {
  background: #eaf2ef;
}
.summary-top {
  font-weight: 600;
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 13px;
  color: var(--ui-muted);
}
.summary-icon {
  width: 28px;
  height: 28px;
  background: #ffffffa8;
  border-radius: 9px;
  transition:
    transform var(--ui-motion-base) var(--ui-ease-out),
    background var(--ui-motion-base);
  display: grid;
  place-items: center;
  color: var(--ui-blue);
}
.summary-icon svg {
  width: 17px;
  height: 17px;
}
.card-arrow {
  transition: transform var(--ui-motion-base) var(--ui-ease-out);
  margin-left: auto;
  color: var(--ui-blue);
}
.summary-value {
  font-size: 32px;
  line-height: 1.2;
  margin: 6px 0;
  font-weight: 700;
  font-variant-numeric: tabular-nums;
}
.summary-value small {
  font-size: 12px;
  font-weight: 400;
  color: var(--ui-muted);
  margin-left: 7px;
}
.summary-foot {
  margin-top: auto;
  display: flex;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 4px 10px;
  font-size: 12px;
  color: var(--ui-muted);
}
.mini-progress {
  position: absolute;
  bottom: 0;
  left: 0;
  width: 100%;
  height: 3px;
  background: #d5e0ec;
}
.mini-progress span {
  display: block;
  height: 100%;
  background: var(--ui-blue);
}
.analytics-grid {
  display: grid;
  grid-template-columns: minmax(0, 1.9fr) minmax(300px, 1fr);
  gap: 16px;
}
.today-title {
  display: flex;
  gap: 10px;
  align-items: center;
}
.today-title h2 {
  font-size: 18px;
}
.today-panel .panel-head {
  margin-bottom: 8px;
}
.today-panel .empty-state {
  padding-block: 16px;
  min-height: 124px;
}
.task-search {
  display: flex;
  align-items: center;
  gap: 8px;
  color: var(--ui-muted);
}
.task-search input {
  border: 0;
  background: transparent;
  min-width: 0;
  width: 142px;
  min-height: 32px;
  padding: 4px 0;
  font-size: 12px;
  box-shadow: none;
}
.today-panel select {
  font-size: 12px;
  min-height: 32px;
  padding: 5px 9px;
}
.today-panel th {
  font-size: 12px;
  padding-top: 12px;
  padding-bottom: 12px;
}
.today-panel td {
  font-size: 13px;
  padding-top: 12px;
  padding-bottom: 12px;
}
.today-panel table {
  min-width: 720px;
}
.resident-cell {
  display: flex;
  align-items: center;
  gap: 10px;
}
.resident-cell .avatar {
  width: 32px;
  height: 32px;
  font-size: 13px;
  background: #ecf2f8;
  color: #315f98;
}
.resident-cell > span:last-child {
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.resident-cell small {
  font-size: 12px;
  color: var(--ui-muted);
}
.time-cell {
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
}
.time-cell span {
  color: var(--ui-muted);
}
.table-note {
  border-top: 1px solid var(--ui-border);
  padding-top: 10px;
  font-size: 12px;
  color: var(--ui-muted);
  display: flex;
  justify-content: space-between;
}
.detail-task-heading {
  display: flex;
  gap: 16px;
  align-items: center;
}
.detail-task-heading > div {
  flex: 1;
}
.task-record {
  padding: 14px;
  border-radius: 12px;
  background: #f3f7fa;
  font-size: 13px;
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.task-record small {
  color: var(--ui-muted);
}
@media (max-width: 1150px) {
  .summary-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .analytics-grid {
    grid-template-columns: minmax(0, 1.7fr) minmax(260px, 1fr);
  }
}
@media (max-width: 950px) {
  .analytics-grid {
    grid-template-columns: minmax(0, 1fr);
  }
  .today-title {
    flex-wrap: wrap;
  }
}
@media (max-width: 600px) {
  .summary-card {
    padding: 12px;
  }
  .summary-value {
    font-size: 28px;
  }
  .dashboard-heading {
    flex-direction: row;
    flex-wrap: wrap;
    align-items: center;
    gap: 8px;
  }
  .dashboard-heading h1 {
    font-size: 23px;
    white-space: nowrap;
  }
  .dashboard-heading-actions {
    flex-wrap: wrap;
    gap: 6px;
    margin-left: auto;
  }
  .dashboard-heading-actions .btn.small {
    padding-inline: 9px;
  }
  .dashboard-heading-actions .icon-btn {
    width: 34px;
    height: 34px;
    min-width: 34px;
  }
  .summary-top {
    gap: 5px;
  }
  .summary-icon {
    width: 24px;
    height: 24px;
  }
  .summary-icon svg {
    width: 15px;
    height: 15px;
  }
  .card-arrow {
    width: 16px;
  }
  .table-note {
    gap: 8px;
    flex-direction: column;
  }
  .today-panel .toolbar {
    width: 100%;
    gap: 8px;
  }
}
@media (max-width: 380px) {
  .summary-card {
    padding: 11px 10px;
  }
  .summary-top {
    gap: 4px;
    font-size: 12px;
  }
  .summary-top > span {
    white-space: nowrap;
  }
  .summary-foot {
    column-gap: 4px;
  }
  .dashboard-heading-actions {
    width: 100%;
    margin: 0;
  }
  .dashboard-heading-actions .icon-btn {
    margin-left: auto;
  }
}
</style>
