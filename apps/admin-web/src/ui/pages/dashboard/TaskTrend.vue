<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import type { TrendPoint } from '@/features/dashboard/api/dashboard'
import UiIcon from '@/ui/components/UiIcon.vue'
import { vSlidingSelection } from '@/ui/composables/interaction'

const props = defineProps<{ points?: TrendPoint[]; loading: boolean }>()
const metric = ref<'total' | 'completed'>('total')
const chart = ref<'bars' | 'trend'>('bars')
const points = computed(() => props.points ?? [])
const sum = computed(() => points.value.reduce((total, point) => total + point[metric.value], 0))
const noActivity = computed(() => points.value.every((point) => point.total === 0))
const ticks = computed(() => {
  const peak = Math.max(1, ...points.value.map((point) => point.total))
  const scale = 10 ** Math.floor(Math.log10(peak / 4))
  const step = Math.max(1, [1, 2, 2.5, 5, 10].map((n) => Math.ceil(n * scale)).find((n) => n * 4 >= peak) ?? 1)
  return Array.from({ length: Math.max(2, Math.ceil(peak / step)) + 1 }, (_, i) => i * step)
})
const height = (value: number) => (100 * value) / ticks.value[ticks.value.length - 1]
const x = (index: number) => (100 * (index + 0.5)) / points.value.length
function path(key: 'total' | 'completed') {
  return points.value.map((p, index) => `${index ? 'L' : 'M'}${x(index)},${100 - height(p[key])}`).join(' ')
}
const area = computed(() => `${path(metric.value)} L${x(points.value.length - 1)},100 L${x(0)},100 Z`)
const day = (date: string) => `周${'日一二三四五六'[new Date(date + 'T12:00:00').getDay()]}`
const rate = (p: TrendPoint) => (p.total ? `${Math.round((100 * p.completed) / p.total)}%` : '—')
const focused = ref<number | null>(null)
const hovered = ref<number | null>(null)
const pinned = ref<number | null>(null)
const selected = computed(() => pinned.value ?? hovered.value ?? focused.value)
const detail = computed(() => (selected.value === null ? undefined : points.value[selected.value]))
const columns = ref<HTMLDivElement>()
function clear() {
  hovered.value = focused.value = pinned.value = null
}
function pin(index: number) {
  const unpin = pinned.value === index
  clear()
  if (!unpin) pinned.value = index
}
function navigate(event: KeyboardEvent, index: number) {
  const last = points.value.length - 1
  const moves: Record<string, number> = {
    ArrowLeft: Math.max(0, index - 1),
    ArrowRight: Math.min(last, index + 1),
    Home: 0,
    End: last
  }
  if (!Object.hasOwn(moves, event.key)) return
  event.preventDefault()
  clear()
  const next = moves[event.key]
  columns.value?.querySelectorAll('button')[next]?.focus()
  focused.value = next
}
watch(() => props.points, clear)
</script>

<template>
  <article class="panel trend-panel" aria-label="照护任务趋势">
    <header class="panel-head">
      <h2>照护任务趋势 <small>近 7 天</small></h2>
      <div class="chart-tools">
        <div v-sliding-selection class="tabs display-tabs" role="group" aria-label="图表类型">
          <button
            v-for="(label, type) in { bars: '柱状图', trend: '折线图' }"
            :key="type"
            :title="label"
            :aria-label="label"
            :aria-pressed="chart === type"
            :class="{ active: chart === type }"
            @click="chart = type"
          >
            <UiIcon :name="type" :size="16" />
          </button>
        </div>
        <div v-sliding-selection class="tabs" role="group" aria-label="任务口径">
          <button
            v-for="(label, mode) in { total: '全部任务', completed: '已完成' }"
            :key="mode"
            :aria-pressed="metric === mode"
            :class="{ active: metric === mode }"
            @click="metric = mode"
          >
            {{ label }}
          </button>
        </div>
      </div>
    </header>
    <div class="chart-summary">
      <strong :key="`${metric}-${sum}`" class="ui-value">{{ points.length ? sum : '—' }}</strong><span
        >项{{ metric === 'total' ? '护理任务' : '已完成任务' }}</span
      >
      <div class="chart-legend">
        <i></i>{{ metric === 'total' ? '任务总量' : '已完成'
        }}<template v-if="metric === 'completed'"><i class="legend-soft"></i>任务总量</template>
      </div>
    </div>
    <div v-if="loading && !points.length" class="empty-state" role="status" aria-busy="true">正在加载趋势…</div>
    <div v-else-if="!points.length" class="empty-state">暂无近七天任务记录</div>
    <div
      v-else
      class="bar-chart"
      :style="{ '--ui-axis': `${Math.max(3, String(ticks[ticks.length - 1]).length + 1)}ch` }"
    >
      <div class="chart-grid" aria-hidden="true">
        <span v-for="tick in ticks" :key="tick" :style="{ bottom: `${height(tick)}%` }">{{ tick }}</span>
      </div>
      <div
        ref="columns"
        class="bars"
        role="group"
        aria-label="逐日任务，左右方向键查看，点击固定，再次点击或按 Escape 取消"
        @pointerleave="hovered = null"
        @keydown.esc="clear"
        @focusout="clear"
      >
        <Transition name="ui-fade"
          ><span v-if="noActivity && !detail" class="quiet-week">近 7 天暂无护理任务</span></Transition
        >
        <Transition name="ui-fade">
          <svg
            v-if="chart === 'trend'"
            :key="metric"
            class="line-plot"
            viewBox="0 0 100 100"
            preserveAspectRatio="none"
            aria-hidden="true"
          >
            <defs>
              <linearGradient :id="`task-area-${metric}`" x1="0" x2="0" y1="0" y2="1">
                <stop stop-color="var(--ui-blue)" stop-opacity=".18" />
                <stop offset="1" stop-color="var(--ui-blue)" stop-opacity=".015" />
              </linearGradient>
            </defs>
            <path :d="area" :fill="`url(#task-area-${metric})`" />
            <path
              v-if="metric === 'completed'"
              :d="path('total')"
              fill="none"
              stroke="#8094a8"
              stroke-width="1.5"
              stroke-dasharray="4 4"
              vector-effect="non-scaling-stroke"
            />
            <path
              :d="path(metric)"
              fill="none"
              stroke="#3579bd"
              stroke-linejoin="round"
              stroke-width="2.6"
              vector-effect="non-scaling-stroke"
            />
          </svg>
        </Transition>
        <button
          v-for="(point, index) in points"
          :key="point.date"
          class="bar-column"
          :class="{ highlighted: selected === index, latest: index === points.length - 1 }"
          :style="{ '--ui-amount': `${height(point[metric])}%`, '--ui-delay': `${index * 30}ms` }"
          :aria-pressed="pinned === index"
          :aria-label="`${point.date} ${day(point.date)}，总任务 ${point.total}，已完成 ${point.completed}，完成率 ${rate(point)}`"
          @pointerenter="$event.pointerType !== 'touch' && (hovered = index)"
          @focus="($event.target as HTMLElement).matches(':focus-visible') && (focused = index)"
          @keydown="navigate($event, index)"
          @click="pin(index)"
        >
          <span class="bar-space">
            <Transition name="ui-fade"
              ><span v-if="chart === 'bars'" class="bar-total" :style="{ height: `${height(point.total)}%` }"
                ><span
                  class="bar-fill"
                  :style="{
                    height: `${metric === 'total' ? 100 : point.total ? (point.completed / point.total) * 100 : 0}%`
                  }"
                ></span
              ></span>
              <span v-else class="line-dot"></span
            ></Transition>
            <span class="bar-label">{{ point[metric] }}</span>
          </span>
          <span class="bar-day"
            >{{ day(point.date) }}<small>{{ point.date.slice(5).replace('-', '/') }}</small></span
          >
        </button>
        <span v-if="!detail" class="compact-hint">轻点日期，查看当日完成情况</span>
        <Transition name="chart-tip">
          <div
            v-if="detail && selected !== null"
            class="chart-tooltip"
            aria-hidden="true"
            :style="{ '--ui-tip-position': `${x(selected)}%` }"
            :class="{ lower: height(detail[metric]) > 52 }"
          >
            <strong
              >{{ detail.date.slice(5).replace('-', '/') }} · {{ day(detail.date)
              }}<UiIcon v-if="pinned !== null" name="lock" :size="13"
            /></strong>
            <span>全部 {{ detail.total }} · 完成 {{ detail.completed }}</span>
            <span
              >完成率 <b>{{ rate(detail) }}</b></span
            >
          </div>
        </Transition>
      </div>
    </div>
    <div class="chart-bottom">
      <UiIcon name="info" :size="14" />任务总量包含已取消任务。<span v-if="points.length">点击日期可固定详情</span>
    </div>
  </article>
</template>

<style scoped>
.trend-panel {
  display: flex;
  flex-direction: column;
  container-type: inline-size;
}
.panel-head,
.chart-tools,
.chart-summary,
.chart-legend,
.chart-bottom,
.chart-tooltip strong {
  display: flex;
  align-items: center;
  gap: 8px;
}
.panel-head {
  flex-wrap: wrap;
  margin-bottom: 10px;
}
h2 {
  font-size: 18px;
}
h2 small {
  font-size: 12px;
  font-weight: 400;
  margin-left: 6px;
  padding-left: 10px;
  border-left: 1px solid var(--ui-border);
  white-space: nowrap;
}
.tabs {
  padding: 4px;
}
.tabs button {
  min-height: 30px;
  padding: 6px 11px;
}
.display-tabs button {
  display: grid;
  place-items: center;
  width: 30px;
  padding: 0;
}
.display-tabs button.active {
  color: var(--ui-blue);
}
.chart-summary {
  font-size: 12px;
  margin-bottom: 30px;
  align-items: baseline;
  flex-wrap: wrap;
  white-space: nowrap;
}
.chart-summary > strong {
  font-size: 29px;
  font-variant-numeric: tabular-nums;
}
.chart-legend {
  margin-left: auto;
  gap: 5px;
}
.chart-legend i {
  background: #3579bd;
  width: 9px;
  height: 9px;
  border-radius: 3px;
  margin-left: 8px;
}
.chart-legend .legend-soft {
  background: #d8e1eb;
  border: 1px solid #8094a8;
}
.empty-state {
  flex: 1;
}
.bar-chart {
  position: relative;
  flex: 1;
  min-height: 174px;
  margin-bottom: 12px;
  font-size: 12px;
  padding-left: var(--ui-axis);
  display: flex;
  font-variant-numeric: tabular-nums;
}
.chart-grid {
  position: absolute;
  inset: 0 0 34px;
}
.chart-grid > span {
  position: absolute;
  inset-inline: 0;
  transform: translateY(50%);
}
.chart-grid > span::after {
  content: '';
  position: absolute;
  inset: 50% 0 auto var(--ui-axis);
  border-top: 1px dashed #dbe4ec;
}
.chart-grid > span:first-child::after {
  border-top-style: solid;
}
.bars {
  flex: 1;
  min-width: 0;
  display: flex;
  position: relative;
}
.line-plot {
  position: absolute;
  inset: 0;
  width: 100%;
  height: calc(100% - 34px);
  pointer-events: none;
  overflow: visible;
}
.bar-column {
  display: flex;
  flex-direction: column;
  align-items: center;
  position: relative;
  flex: 1 1 0;
  min-width: 0;
  padding: 0;
  border: 0;
  background: transparent;
  color: var(--ui-ink);
  border-radius: 10px;
}
.bar-column::before {
  position: absolute;
  content: '';
  inset: -12px 6% 0;
  background: var(--ui-mist);
  opacity: 0;
  border-radius: 10px;
  transition: opacity var(--ui-motion-fast);
}
.bar-column.highlighted::before {
  opacity: 0.28;
}
.bar-column[aria-pressed='true']::before {
  box-shadow: inset 0 0 0 1px var(--ui-glass);
}
.bar-space {
  position: relative;
  width: 48%;
  max-width: 46px;
  flex: 1;
  display: flex;
  align-items: flex-end;
  justify-content: center;
}
.bar-total {
  width: 100%;
  border-radius: 7px 7px 0 0;
  background: #d8e1eb;
  position: relative;
  overflow: hidden;
  transform-origin: bottom;
  animation: grow-bar 440ms var(--ui-ease-out) var(--ui-delay) backwards;
}
.bar-fill {
  width: 100%;
  position: absolute;
  left: 0;
  bottom: 0;
  border-radius: inherit;
  background: linear-gradient(180deg, #3579bd, var(--ui-blue));
}
.bar-total,
.bar-fill {
  transition:
    height var(--ui-motion-slow) var(--ui-ease-out),
    box-shadow var(--ui-motion-base);
}
.latest .bar-fill {
  background: #164e88;
}
.highlighted .bar-fill {
  background: var(--ui-blue);
  box-shadow: inset 0 2px 0 #ffffff30;
}
.line-dot {
  position: absolute;
  width: 10px;
  height: 10px;
  border-radius: 50%;
  background: white;
  border: 2px solid #3579bd;
  bottom: var(--ui-amount);
  transform: translateY(50%);
  transition:
    bottom var(--ui-motion-slow) var(--ui-ease-out),
    box-shadow var(--ui-motion-fast);
}
.highlighted .line-dot {
  box-shadow: 0 0 0 5px #88a8d94d;
  background: var(--ui-blue);
}
.bar-label {
  font-size: 12px;
  font-weight: 700;
  position: absolute;
  bottom: calc(var(--ui-amount) + 7px);
  line-height: 1.2;
  text-shadow: 0 0 3px white;
  transition: bottom var(--ui-motion-slow) var(--ui-ease-out);
}
.bar-day {
  position: relative;
  display: flex;
  align-items: center;
  height: 34px;
  gap: 4px;
  white-space: nowrap;
}
.bar-day small {
  font-size: 12px;
}
:is(.latest, .highlighted) .bar-day {
  font-weight: 700;
  color: var(--ui-blue);
}
.quiet-week {
  position: absolute;
  inset: 0 0 34px;
  margin: auto;
  border-radius: 12px;
  width: max-content;
  height: max-content;
  padding: 5px 12px;
  background: var(--ui-surface);
  pointer-events: none;
}
.compact-hint {
  display: none;
}
.chart-tooltip {
  pointer-events: none;
  position: absolute;
  z-index: 1;
  top: -28px;
  left: clamp(92px, var(--ui-tip-position), 100% - 92px);
  width: 184px;
  padding: 8px 13px;
  background: var(--ui-surface);
  box-shadow: 0 6px 24px #36536b22;
  border: 1px solid var(--ui-border);
  border-radius: 12px;
  transform: translateX(-50%);
  display: grid;
  gap: 4px;
  transition:
    left var(--ui-motion-fast) var(--ui-ease-out),
    top var(--ui-motion-base) var(--ui-ease-out);
}
.chart-tooltip.lower {
  top: calc(100% - 111px);
}
.chart-tooltip strong {
  justify-content: space-between;
  color: var(--ui-blue);
}
.chart-bottom {
  font-size: 12px;
  flex-wrap: wrap;
  gap: 5px;
}
.chart-bottom span {
  margin-left: auto;
}
.chart-tip-enter-active,
.chart-tip-leave-active {
  transition:
    opacity var(--ui-motion-fast),
    translate var(--ui-motion-fast) var(--ui-ease-out);
}
.chart-tip-enter-from,
.chart-tip-leave-to {
  opacity: 0;
  translate: 0 4px;
}
@keyframes grow-bar {
  from {
    transform: scaleY(0);
  }
}
@container (max-width: 530px) {
  .bar-day small {
    display: none;
  }
}
@container (max-width: 435px) {
  .chart-summary {
    row-gap: 3px;
  }
  .chart-summary > strong {
    font-size: 26px;
  }
  .chart-tooltip,
  .chart-tooltip.lower {
    top: auto;
    bottom: -39px;
    left: auto;
    right: 0;
    width: calc(100% + var(--ui-axis));
    min-height: 38px;
    transform: none;
    display: flex;
    align-items: center;
    justify-content: space-around;
    padding: 6px;
    gap: 4px;
    background: var(--ui-soft);
    border-radius: 9px;
    box-shadow: none;
  }
  .chart-tooltip strong {
    gap: 3px;
  }
  .chart-tooltip strong svg {
    display: none;
  }
  .bar-chart {
    margin-bottom: 46px;
  }
  .compact-hint {
    display: block;
    position: absolute;
    bottom: -32px;
    right: 0;
    width: calc(100% + var(--ui-axis));
    text-align: center;
    padding: 6px 0;
    color: var(--ui-ink);
    pointer-events: none;
  }
  .compact-hint:has(+ .chart-tooltip) {
    visibility: hidden;
  }
  .chart-bottom span {
    display: none;
  }
  .chart-tools {
    width: 100%;
    justify-content: space-between;
  }
  .chart-summary {
    margin-bottom: 28px;
  }
  .chart-legend {
    gap: 3px;
  }
  .chart-legend i {
    margin-left: 2px;
  }
}
</style>
