<script setup lang="ts">
import { computed, ref } from 'vue'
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
const chartMode = ref('total')
const trend = computed(() => charts.value?.taskTrend ?? [])
const maxTasks = computed(() => Math.ceil(Math.max(1, ...trend.value.map((p) => p.total)) / 2) * 2)
const chartTotal = computed(() =>
  trend.value.reduce((sum, p) => sum + (chartMode.value === 'total' ? p.total : p.completed), 0)
)
const tasksMeta = (value: number | undefined) => value ?? '—'
const percent = (n: number, total: number) => (total ? Math.round((n / total) * 100) : 0)
const weekdays = ['日', '一', '二', '三', '四', '五', '六']
const day = (date: string) => `周${weekdays[new Date(date + 'T12:00:00').getDay()]}`
</script>
<template>
  <div class="page-stack dashboard">
    <div class="page-heading dashboard-heading">
      <div>
        <h1>首页概览</h1>
      </div>
      <div class="dashboard-heading-actions">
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
        <div class="summary-value">{{ tasksMeta(overview?.activeResidents) }}<small>位</small></div>
        <div class="summary-foot">共 {{ overview?.totalResidents ?? '—' }} 份老人档案</div>
      </RouterLink>
      <RouterLink to="/beds" class="summary-card beds-summary"
        ><div class="summary-top">
          <span class="summary-icon"><UiIcon name="bed" /></span><span>床位入住</span
          ><UiIcon class="card-arrow" name="arrow-up-right" :size="19" />
        </div>
        <div class="summary-value">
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
        <div class="summary-value">{{ tasksMeta(overview?.todayTotalTasks) }}<small>项</small></div>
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
        <div class="summary-value">{{ overview ? completionRate : '—' }}<small>%</small></div>
        <div class="summary-foot">已完成 {{ overview?.todayCompletedTasks ?? '—' }} 项</div></RouterLink
      >
    </section>
    <section class="analytics-grid">
      <article class="panel trend-panel">
        <header class="panel-head">
          <div>
            <h2>照护任务趋势 <span class="subtle-divider">/</span><small>近 7 天</small></h2>
          </div>
          <div class="tabs">
            <button
              :aria-pressed="chartMode === 'total'"
              :class="{ active: chartMode === 'total' }"
              @click="chartMode = 'total'"
            >
              全部任务</button
            ><button
              :aria-pressed="chartMode === 'completed'"
              :class="{ active: chartMode === 'completed' }"
              @click="chartMode = 'completed'"
            >
              已完成
            </button>
          </div>
        </header>
        <div class="chart-summary">
          <strong>{{ charts ? chartTotal : '—' }}</strong><span
            >项{{ chartMode === 'total' ? '护理任务' : '已完成任务' }}</span
          >
          <div class="chart-legend">
            <i></i>{{ chartMode === 'total' ? '任务总量' : '已完成'
            }}<template v-if="chartMode === 'completed'"><i class="legend-soft"></i>任务总量</template>
          </div>
        </div>
        <div v-if="loading && !charts" class="empty-state">正在加载趋势…</div>
        <div v-else-if="!trend.length" class="empty-state">暂无近七天任务记录</div>
        <div
          v-else
          class="bar-chart"
          role="img"
          :aria-label="trend.map((p) => `${p.date}：总任务${p.total}，完成${p.completed}`).join('；')"
        >
          <div class="chart-grid">
            <span>{{ maxTasks }}</span><span>{{ maxTasks / 2 }}</span
            ><span>0</span>
          </div>
          <div class="bars">
            <div v-for="(point, index) in trend" :key="point.date" class="bar-column">
              <div class="bar-space">
                <div class="bar-total" :style="{ height: `${(point.total / maxTasks) * 100}%` }">
                  <div
                    class="bar-fill"
                    :class="{ latest: index === trend.length - 1 }"
                    :style="{
                      height: `${chartMode === 'total' ? 100 : point.total ? (point.completed / point.total) * 100 : 0}%`
                    }"
                  ></div>
                </div>
                <span
                  class="bar-label"
                  :style="{
                    bottom: `calc(${((chartMode === 'total' ? point.total : point.completed) / maxTasks) * 100}% + 4px)`
                  }"
                  >{{ chartMode === 'total' ? point.total : point.completed }}</span
                >
              </div>
              <span class="bar-day" :class="{ today: index === trend.length - 1 }"
                >{{ day(point.date) }}<small>{{ point.date.slice(5).replace('-', '/') }}</small></span
              >
            </div>
          </div>
        </div>
        <div class="chart-bottom">
          <UiIcon name="info" :size="13" /><span>根据实际护理任务汇总，包含已取消任务。</span>
        </div>
      </article>
      <article class="panel occupancy-panel">
        <header class="panel-head">
          <h2>床位使用分布</h2>
          <RouterLink to="/beds" class="btn icon-btn small" aria-label="查看床位"
            ><UiIcon name="arrow-up-right" :size="16"
          /></RouterLink>
        </header>
        <div class="bed-ring">
          <svg viewBox="0 0 180 180" aria-hidden="true">
            <circle cx="90" cy="90" r="69" fill="none" stroke="#dbe4ec" stroke-width="18" />
            <circle
              cx="90"
              cy="90"
              r="69"
              fill="none"
              stroke="var(--ui-blue)"
              stroke-width="18"
              stroke-linecap="round"
              :stroke-dasharray="`${bedRate * 4.335} 433.54`"
              transform="rotate(-90 90 90)"
            />
            <circle cx="90" cy="90" r="48" fill="none" stroke="#e4eaf0" stroke-dasharray="1 6" />
          </svg>
          <div>
            <strong>{{ overview ? bedRate : '—' }}<small>%</small></strong
            ><span>整体入住率</span>
          </div>
        </div>
        <div class="occupancy-legend">
          <span
            ><i></i>已入住 <strong>{{ overview?.occupiedBeds ?? '—' }}</strong></span
          ><span
            ><i></i>空闲 <strong>{{ overview?.freeBeds ?? '—' }}</strong></span
          >
        </div>
        <div class="building-list">
          <div v-for="building in charts?.bedUsage" :key="building.buildingId">
            <span>{{ building.buildingName }}</span>
            <div class="building-track">
              <span :style="{ width: `${percent(building.occupied, building.total)}%` }"></span>
            </div>
            <strong
              >{{ building.occupied }}<small> / {{ building.total }}</small></strong
            >
          </div>
          <span v-if="!charts?.bedUsage?.length" class="muted">暂无楼栋使用记录</span>
        </div>
      </article>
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
      <div v-else-if="tasksLoading" class="empty-state">正在加载今日安排…</div>
      <div v-else-if="!visibleTasks.length" class="empty-state">
        <UiIcon name="calendar" :size="28" />当前没有匹配的任务<RouterLink
          v-if="auth.isSupervisor"
          to="/care-plans"
          class="btn small"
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
      ><div v-if="detailLoading" class="empty-state">正在加载…</div>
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
  transition:
    border-color var(--ui-motion-fast, 160ms) var(--ui-ease-out, cubic-bezier(0.22, 1, 0.36, 1)),
    box-shadow var(--ui-motion-fast, 160ms) var(--ui-ease-out, cubic-bezier(0.22, 1, 0.36, 1));
}
.summary-card:hover {
  border-color: var(--ui-blue);
  box-shadow: 0 6px 18px #254e7410;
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
  display: grid;
  place-items: center;
  color: var(--ui-blue);
}
.summary-icon svg {
  width: 17px;
  height: 17px;
}
.card-arrow {
  margin-left: auto;
  color: var(--ui-blue);
}
.summary-value {
  font-size: 32px;
  line-height: 1.2;
  margin: 10px 0 8px;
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
.trend-panel,
.occupancy-panel {
  padding: 18px;
}
.trend-panel .panel-head {
  margin-bottom: 10px;
}
.trend-panel h2,
.occupancy-panel h2 {
  font-size: 18px;
}
.trend-panel h2 small {
  font-size: 12px;
  color: var(--ui-muted);
  font-weight: 400;
  white-space: nowrap;
}
.subtle-divider {
  color: var(--ui-ink);
  margin: 0 8px;
  font-size: 13px;
}
.trend-panel .tabs button {
  padding: 7px 10px;
  font-size: 12px;
}
.chart-summary {
  display: flex;
  align-items: baseline;
  gap: 8px;
  margin-bottom: 24px;
}
.chart-summary > strong {
  font-size: 28px;
  font-weight: 700;
  font-variant-numeric: tabular-nums;
}
.chart-summary > span,
.chart-legend {
  font-size: 12px;
  color: var(--ui-muted);
}
.chart-legend {
  margin-left: auto;
  display: flex;
  align-items: center;
  gap: 6px;
}
.chart-legend i {
  background: #3579bd;
  width: 9px;
  height: 9px;
  border-radius: 2px;
  margin-left: 8px;
}
.chart-legend i.legend-soft {
  background: #d8e1eb;
  border: 1px solid #8094a8;
}
.bar-chart {
  height: 177px;
  position: relative;
  padding-left: 34px;
}
.chart-grid {
  position: absolute;
  inset: 0 0 37px;
  color: var(--ui-muted);
  font-size: 12px;
}
.chart-grid span {
  position: absolute;
  left: 0;
  right: 0;
  transform: translateY(-50%);
}
.chart-grid span:nth-child(1) {
  top: 0;
}
.chart-grid span:nth-child(2) {
  top: 50%;
}
.chart-grid span:nth-child(3) {
  top: 100%;
}
.chart-grid span::after {
  content: '';
  position: absolute;
  left: 34px;
  top: 50%;
  right: 0;
  border-top: 1px dashed #cbd5df;
}
.bars {
  position: relative;
  height: 100%;
  display: flex;
  gap: 12px;
  justify-content: space-around;
}
.bar-column {
  display: flex;
  flex-direction: column;
  align-items: center;
  flex: 1;
  min-width: 0;
}
.bar-space {
  position: relative;
  height: 140px;
  width: 70%;
  max-width: 48px;
  display: flex;
  flex-direction: column;
  justify-content: flex-end;
}
.bar-total {
  width: 100%;
  border-radius: 5px 5px 0 0;
  background: #d8e1eb;
  overflow: hidden;
  position: relative;
  box-shadow: inset 0 0 0 1px #8094a8;
}
.bar-fill {
  width: 100%;
  position: absolute;
  bottom: 0;
  border-radius: 5px 5px 0 0;
  background: #3579bd;
}
.bar-total,
.bar-fill {
  transition: height var(--ui-motion-slow, 360ms) var(--ui-ease-out, cubic-bezier(0.22, 1, 0.36, 1));
}
.bar-fill.latest {
  background: #164e88;
}
.bar-label {
  font-size: 12px;
  font-weight: 700;
  color: var(--ui-ink);
  position: absolute;
  left: 50%;
  transform: translateX(-50%);
  line-height: 1.2;
  transition: bottom var(--ui-motion-slow, 360ms) var(--ui-ease-out, cubic-bezier(0.22, 1, 0.36, 1));
}
.bar-day {
  font-size: 12px;
  margin-top: 8px;
  color: var(--ui-muted);
  display: flex;
  gap: 4px;
  align-items: center;
  white-space: nowrap;
}
.bar-day small {
  font-size: 12px;
  color: var(--ui-muted);
}
.bar-day.today {
  color: var(--ui-blue);
  font-weight: 600;
}
.chart-bottom {
  display: flex;
  gap: 6px;
  margin-top: 10px;
  color: var(--ui-muted);
  font-size: 12px;
  align-items: center;
}
.occupancy-panel .panel-head {
  margin-bottom: 0;
}
.bed-ring {
  width: 136px;
  height: 136px;
  margin: 0 auto;
  position: relative;
}
.bed-ring svg {
  width: 100%;
  height: 100%;
  transform: rotate(7deg);
}
.bed-ring circle[stroke-linecap] {
  transition: stroke-dasharray var(--ui-motion-slow, 360ms) var(--ui-ease-out, cubic-bezier(0.22, 1, 0.36, 1));
}
.bed-ring > div {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-direction: column;
}
.bed-ring strong {
  font-size: 29px;
  font-weight: 700;
  font-variant-numeric: tabular-nums;
}
.bed-ring small {
  font-size: 15px;
  margin-left: 2px;
}
.bed-ring span {
  font-size: 12px;
  color: var(--ui-muted);
  margin-top: 4px;
}
.occupancy-legend {
  display: flex;
  gap: 22px;
  justify-content: center;
  font-size: 12px;
  color: var(--ui-muted);
  margin: 0 0 12px;
}
.occupancy-legend span {
  display: flex;
  gap: 6px;
  align-items: center;
}
.occupancy-legend i {
  height: 8px;
  width: 8px;
  border-radius: 50%;
  background: var(--ui-blue);
}
.occupancy-legend span + span i {
  background: #dbe4ec;
  border: 1px solid #8094a8;
}
.occupancy-legend strong {
  font-weight: 700;
  color: var(--ui-ink);
}
.building-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
  border-top: 1px solid var(--ui-border);
  padding-top: 12px;
}
.building-list > div {
  display: flex;
  align-items: center;
  gap: 12px;
  font-size: 12px;
}
.building-list > div > span {
  width: 72px;
  color: var(--ui-muted);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.building-list strong {
  font-size: 12px;
  font-weight: 700;
  min-width: 46px;
  text-align: right;
}
.building-list strong small {
  font-size: 12px;
  font-weight: 400;
  color: var(--ui-muted);
}
.building-track {
  height: 7px;
  border-radius: 4px;
  background: #dbe4ec;
  flex: 1;
  overflow: hidden;
}
.building-track span {
  display: block;
  height: 100%;
  background: #3579bd;
  border-radius: 4px;
}
.mini-progress span,
.building-track span {
  transition: width var(--ui-motion-slow, 360ms) var(--ui-ease-out, cubic-bezier(0.22, 1, 0.36, 1));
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
  .chart-legend {
    display: none;
  }
  .trend-panel .panel-head {
    flex-wrap: wrap;
  }
  .bars {
    gap: 8px;
  }
  .bar-day small {
    display: none;
  }
}
@media (max-width: 950px) {
  .analytics-grid {
    grid-template-columns: 1fr;
  }
  .occupancy-panel {
    display: grid;
    grid-template-columns: 1fr 1fr;
  }
  .occupancy-panel .panel-head {
    grid-column: 1/-1;
  }
  .bed-ring {
    grid-row: 2/4;
  }
  .building-list {
    grid-column: 2;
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
    align-items: center;
  }
  .dashboard-heading h1 {
    font-size: 24px;
  }
  .occupancy-panel {
    display: block;
  }
  .table-note {
    gap: 8px;
    flex-direction: column;
  }
  .today-panel .toolbar {
    width: 100%;
    gap: 8px;
  }
  .chart-bottom {
    align-items: flex-start;
  }
}
</style>
