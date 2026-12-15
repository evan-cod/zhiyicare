<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import type { BedUsage, Overview } from '@/features/dashboard/api/dashboard'
import { taskStatus } from '@/shared/constants/status'
import UiIcon from '@/ui/components/UiIcon.vue'

const props = defineProps<{ overview: Overview | null; buildings?: BedUsage[]; supervisor: boolean }>()
const filter = defineModel<string>('filter', { required: true })
const pinnedBuilding = ref('')
const preview = ref('')
const rows = computed(() => {
  if (props.supervisor)
    return (props.buildings ?? []).map((b) => ({
      key: String(b.buildingId),
      name: b.buildingName,
      count: b.occupied,
      total: b.total
    }))
  const current = props.overview
  if (!current) return []
  return Object.entries({
    PENDING: current.todayPendingTasks,
    IN_PROGRESS: current.todayInProgressTasks,
    COMPLETED: current.todayCompletedTasks,
    CANCELLED: current.todayCancelledTasks
  }).map(([key, count]) => ({ key, name: taskStatus[key].label, count, total: current.todayTotalTasks }))
})
const pinned = computed(() => (props.supervisor ? pinnedBuilding.value : filter.value))
const active = computed(() => rows.value.find((row) => row.key === (preview.value || pinned.value)))
const total = computed(
  () => active.value?.total ?? (props.supervisor ? props.overview?.totalBeds : props.overview?.todayTotalTasks)
)
const count = computed(
  () => active.value?.count ?? (props.supervisor ? props.overview?.occupiedBeds : props.overview?.todayCompletedTasks)
)
const caption = computed(() => active.value?.name ?? (props.supervisor ? '整体入住率' : '今日完成率'))
const fraction = (n: number, all: number) => (all ? (100 * n) / all : 0)
const percent = computed(() => fraction(count.value ?? 0, total.value ?? 0))
const remaining = computed(() => (active.value ? active.value.total - active.value.count : props.overview?.freeBeds))
function choose(key: string) {
  preview.value = ''
  if (props.supervisor) pinnedBuilding.value = key
  else filter.value = key
}
watch(
  () => props.buildings,
  () => {
    if (!rows.value.some((row) => row.key === pinnedBuilding.value)) pinnedBuilding.value = ''
    preview.value = ''
  }
)
</script>
<template>
  <article class="panel occupancy-panel" @keydown.esc="choose('')">
    <header class="panel-head">
      <h2>{{ supervisor ? '床位使用分布' : '我的任务分布' }}</h2>
      <button v-if="pinned" class="reset-selection" @click="choose('')">
        {{ supervisor ? '全部楼栋' : '清除筛选' }}
      </button>
      <RouterLink
        :to="supervisor ? '/beds' : '/my-tasks'"
        class="btn icon-btn small"
        :aria-label="supervisor ? '查看床位' : '查看我的任务'"
        ><UiIcon name="arrow-up-right" :size="16"
      /></RouterLink>
    </header>
    <div class="distribution-body">
      <div class="distribution-summary">
        <div class="bed-ring">
          <svg viewBox="0 0 144 144" aria-hidden="true">
            <circle cx="72" cy="72" r="57" fill="none" stroke="#dbe4ec" stroke-width="14" />
            <circle
              class="ring-value"
              cx="72"
              cy="72"
              r="57"
              fill="none"
              stroke="var(--ui-blue)"
              stroke-width="14"
              pathLength="100"
              stroke-dasharray="100 100"
              :stroke-linecap="percent > 2 && percent < 98 ? 'round' : 'butt'"
              :style="{ strokeDashoffset: 100 - percent }"
              transform="rotate(-90 72 72)"
            />
            <circle
              cx="72"
              cy="72"
              r="45"
              fill="none"
              stroke="var(--ui-glass)"
              stroke-opacity=".6"
              stroke-dasharray="1 6.07"
            />
          </svg>
          <div :key="active?.key ?? 'all'" class="ring-label ui-value">
            <strong v-if="!supervisor && total === 0">0<small> 项</small></strong>
            <strong v-else>{{ total ? Math.round(percent) : '—' }}<small v-if="total">%</small></strong>
            <span :title="caption">{{ !supervisor && total === 0 && !active ? '今日任务' : caption }}</span>
          </div>
        </div>
        <div class="occupancy-legend">
          <span
            ><i></i>{{ supervisor ? '已入住' : (active?.name ?? '已完成') }} <strong>{{ count ?? '—' }}</strong></span
          >
          <span
            ><i></i>{{ supervisor ? '空闲' : '总计' }}
            <strong>{{ (supervisor ? remaining : total) ?? '—' }}</strong></span
          >
        </div>
      </div>
      <div
        class="building-list"
        role="group"
        :aria-label="supervisor ? '选择楼栋查看入住率' : '按状态筛选下方今日护理安排'"
      >
        <button
          v-for="row in rows"
          :key="row.key"
          :aria-pressed="pinned === row.key"
          :class="{ previewed: active?.key === row.key }"
          :aria-label="
            supervisor
              ? `${row.name}，入住 ${row.count} 床，共 ${row.total} 床`
              : `筛选今日安排，${row.name} ${row.count} 项`
          "
          :title="supervisor ? row.name : `筛选今日安排 · ${row.name}`"
          @pointerenter="$event.pointerType !== 'touch' && (preview = row.key)"
          @pointerleave="preview = ''"
          @focus="($event.target as HTMLElement).matches(':focus-visible') && (preview = row.key)"
          @blur="preview = ''"
          @click="choose(pinned === row.key ? '' : row.key)"
        >
          <span>{{ row.name }}</span><span class="building-track"
            ><span :style="{ width: `${fraction(row.count, row.total)}%` }"></span
          ></span>
          <strong
            >{{ row.count }}<small v-if="supervisor"> / {{ row.total }}</small></strong
          >
        </button>
        <span v-if="!rows.length && overview" class="muted">{{
          supervisor ? '暂无楼栋使用记录' : '暂无任务记录'
        }}</span>
      </div>
    </div>
  </article>
</template>
<style scoped>
.occupancy-panel {
  display: flex;
  flex-direction: column;
}
.panel-head {
  margin-bottom: 0;
  gap: 8px;
}
h2 {
  font-size: 18px;
  margin-right: auto;
}
.reset-selection {
  padding: 4px 6px;
  border: 0;
  background: transparent;
  color: var(--ui-blue);
  font-size: 12px;
  border-radius: 7px;
  transition: background var(--ui-motion-fast);
}
.reset-selection:hover {
  background: var(--ui-soft);
}
.distribution-body {
  flex: 1;
  display: flex;
  flex-direction: column;
  justify-content: center;
}
.bed-ring {
  position: relative;
  width: 142px;
  height: 142px;
  margin: 0 auto;
}
.bed-ring svg {
  width: 100%;
  height: 100%;
}
.ring-value {
  transition: stroke-dashoffset 500ms var(--ui-ease-out);
  animation: ring-in 660ms var(--ui-ease-out);
}
@keyframes ring-in {
  from {
    stroke-dashoffset: 100;
  }
}
.ring-label {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-direction: column;
}
.ring-label strong {
  font-size: 29px;
  font-variant-numeric: tabular-nums;
}
.ring-label small {
  font-size: 15px;
  margin-left: 2px;
}
.ring-label span {
  font-size: 12px;
  margin-top: 3px;
  max-width: 80px;
  text-overflow: ellipsis;
  white-space: nowrap;
  overflow: hidden;
}
.occupancy-legend {
  display: flex;
  gap: 22px;
  justify-content: center;
  font-size: 12px;
  margin: 2px 0 12px;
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
.building-list {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 2px;
  border-top: 1px solid var(--ui-border);
  padding-top: 8px;
  max-height: 152px;
  overflow-y: auto;
  scrollbar-width: thin;
  font-size: 12px;
}
.building-list button {
  display: flex;
  align-items: center;
  gap: 12px;
  border: 0;
  padding: 6px 8px;
  background: transparent;
  border-radius: 8px;
  font-size: 12px;
  text-align: left;
  color: var(--ui-ink);
  outline-offset: -2px;
  transition:
    background var(--ui-motion-fast),
    box-shadow var(--ui-motion-fast);
}
.building-list button.previewed {
  background: var(--ui-soft);
}
.building-list button[aria-pressed='true'] {
  box-shadow: inset 0 0 0 1px var(--ui-glass);
}
.building-list button > span:first-child {
  width: min(32%, 80px);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.building-list strong {
  min-width: 45px;
  text-align: right;
  font-variant-numeric: tabular-nums;
}
.building-list small {
  font-size: 12px;
  font-weight: 400;
}
.building-track {
  flex: 1;
  border-radius: 6px;
  background: #dbe4ec;
  height: 7px;
  overflow: hidden;
  transition: transform var(--ui-motion-base) var(--ui-ease-out);
}
.building-track span {
  display: block;
  height: 100%;
  border-radius: inherit;
  background: #3579bd;
}
.previewed .building-track span {
  background: var(--ui-blue);
}
@media (prefers-reduced-motion: no-preference) {
  .previewed .building-track {
    transform: scaleY(1.25);
  }
}
@media (min-width: 601px) and (max-width: 950px) {
  .distribution-body {
    flex-direction: row;
    align-items: center;
    justify-content: space-evenly;
    gap: 24px;
  }
  .building-list {
    flex: 1;
    border: 0;
    max-width: 60%;
  }
}
</style>
