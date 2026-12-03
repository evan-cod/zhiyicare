<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import * as echarts from 'echarts'
import { useAuthStore } from '@/stores/auth'
import ZyIcon from '@/shared/components/ZyIcon.vue'
import { dashboardApi, type Charts, type Overview } from '../api/dashboard'

const auth = useAuthStore()
const overview = ref<Overview | null>(null)
const charts = ref<Charts | null>(null)
const loading = ref(true)
const errorText = ref('')

const trendRef = ref<HTMLDivElement>()
const bedRef = ref<HTMLDivElement>()
let trendChart: echarts.ECharts | null = null
let bedChart: echarts.ECharts | null = null

const scopeLabel = computed(() => {
  if (overview.value?.scope === 'ALL') return '全机构数据'
  if (overview.value?.scope === 'SYSTEM') return '系统运行视角'
  return '本人负责范围'
})

const completionRate = computed(() => {
  const o = overview.value
  if (!o || !o.todayTotalTasks) return 0
  return Math.round((o.todayCompletedTasks / o.todayTotalTasks) * 100)
})

const bedRate = computed(() => {
  const o = overview.value
  if (!o || !o.totalBeds) return 0
  return Math.round((o.occupiedBeds / o.totalBeds) * 100)
})

const trendAvg = computed(() => {
  const points = charts.value?.taskTrend ?? []
  if (!points.length) return 0
  return Math.round(points.reduce((sum, p) => sum + p.total, 0) / points.length)
})

const scopeChip = computed(() => {
  if (overview.value?.scope === 'SYSTEM') return '系统管理员不接触老人业务数据'
  return '数据范围随账号权限自动收敛'
})

async function load() {
  loading.value = true
  errorText.value = ''
  try {
    const [o, c] = await Promise.all([dashboardApi.overview(), dashboardApi.charts(14)])
    overview.value = o
    charts.value = c
    // 图表容器由 v-if 控制，需等 DOM 更新完成后才有尺寸，否则 init 得到 0×0 空白画布
    await nextTick()
    observeContainers()
    renderCharts()
  } catch (e: any) {
    errorText.value = e?.message ?? '统计加载失败'
  } finally {
    loading.value = false
  }
}

const axisLabel = { color: '#a19cb4', fontSize: 11, fontFamily: 'Inter, sans-serif' }

function renderCharts() {
  if (!charts.value) return
  if (trendRef.value) {
    trendChart ??= echarts.init(trendRef.value)
    trendChart.setOption({
      grid: { left: 34, right: 16, top: 34, bottom: 28 },
      tooltip: {
        trigger: 'axis',
        backgroundColor: '#17161c',
        borderWidth: 0,
        padding: [8, 12],
        textStyle: { color: '#fff', fontSize: 12 },
        axisPointer: { lineStyle: { color: '#d8d3ea' } }
      },
      legend: {
        right: 0, top: 0, itemWidth: 8, itemHeight: 8, icon: 'circle',
        textStyle: { color: '#6f6b80', fontSize: 11.5 }
      },
      xAxis: {
        type: 'category',
        data: charts.value.taskTrend.map((p) => p.date.slice(5)),
        axisLine: { show: false },
        axisTick: { show: false },
        axisLabel
      },
      yAxis: {
        type: 'value',
        splitLine: { lineStyle: { color: '#f1eef8' } },
        axisLabel
      },
      series: [
        {
          name: '任务总数', type: 'line', smooth: .45, symbol: 'circle', symbolSize: 6, showSymbol: false,
          data: charts.value.taskTrend.map((p) => p.total),
          lineStyle: { color: '#5e55d6', width: 2.4 },
          itemStyle: { color: '#5e55d6', borderColor: '#fff', borderWidth: 2 },
          areaStyle: {
            color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [
              { offset: 0, color: 'rgba(94,85,214,.20)' },
              { offset: 1, color: 'rgba(94,85,214,0)' }
            ])
          },
          emphasis: { focus: 'series' }
        },
        {
          name: '已完成', type: 'line', smooth: .45, symbol: 'circle', symbolSize: 6, showSymbol: false,
          data: charts.value.taskTrend.map((p) => p.completed),
          lineStyle: { color: '#e08aa5', width: 2.2 },
          itemStyle: { color: '#e08aa5', borderColor: '#fff', borderWidth: 2 },
          emphasis: { focus: 'series' }
        }
      ]
    })
  }
  if (bedRef.value) {
    bedChart ??= echarts.init(bedRef.value)
    bedChart.setOption({
      grid: { left: 30, right: 12, top: 26, bottom: 26 },
      tooltip: {
        trigger: 'axis',
        backgroundColor: '#17161c',
        borderWidth: 0,
        padding: [8, 12],
        textStyle: { color: '#fff', fontSize: 12 },
        axisPointer: { type: 'shadow', shadowStyle: { color: 'rgba(94,85,214,.06)' } }
      },
      xAxis: {
        type: 'category',
        data: charts.value.bedUsage.map((b) => b.buildingName),
        axisLine: { show: false },
        axisTick: { show: false },
        axisLabel
      },
      yAxis: {
        type: 'value', minInterval: 1,
        splitLine: { lineStyle: { color: '#f1eef8' } },
        axisLabel
      },
      series: [
        {
          name: '已占用', type: 'bar', stack: 'beds', barWidth: 28,
          data: charts.value.bedUsage.map((b) => b.occupied),
          itemStyle: {
            color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [
              { offset: 0, color: '#8b80ea' },
              { offset: 1, color: '#6a5fdc' }
            ]),
            borderRadius: [8, 8, 0, 0]
          }
        },
        {
          name: '空闲', type: 'bar', stack: 'beds',
          data: charts.value.bedUsage.map((b) => Math.max(b.total - b.occupied, 0)),
          itemStyle: { color: '#ece9f8', borderRadius: [8, 8, 0, 0] }
        }
      ]
    })
  }
}

function resize() {
  trendChart?.resize()
  bedChart?.resize()
}

/** 容器尺寸变化（侧栏折叠、窗口缩放）时保持图表清晰。 */
let resizeObserver: ResizeObserver | null = null

function observeContainers() {
  if (typeof ResizeObserver === 'undefined') return
  resizeObserver?.disconnect()
  resizeObserver = new ResizeObserver(() => resize())
  if (trendRef.value) resizeObserver.observe(trendRef.value)
  if (bedRef.value) resizeObserver.observe(bedRef.value)
}

onMounted(() => {
  load()
  window.addEventListener('resize', resize)
})
onBeforeUnmount(() => {
  window.removeEventListener('resize', resize)
  resizeObserver?.disconnect()
  trendChart?.dispose()
  bedChart?.dispose()
})
watch(() => auth.me?.id, load)
</script>

<template>
  <div class="page">
    <div class="page-head">
      <div>
        <h2 class="page-title">今日照护概览</h2>
        <div class="page-sub">
          {{ scopeLabel }}
          <template v-if="overview"> · 数据截至 {{ overview.dataAsOf.replace('T', ' ') }}</template>
        </div>
      </div>
      <el-button :loading="loading" @click="load">
        <ZyIcon name="refresh" :size="15" style="margin-right: 6px" />刷新
      </el-button>
    </div>

    <el-alert v-if="errorText" :title="errorText" type="error" show-icon :closable="false" style="margin-bottom: 16px" />

    <el-skeleton v-if="loading && !overview" :rows="6" animated />

    <template v-else-if="overview">
      <div class="stat-grid">
        <div class="stat tone-lilac">
          <div class="stat-label"><span class="stat-icon"><ZyIcon name="users" :size="16" /></span>在住老人</div>
          <div class="stat-value">{{ overview.activeResidents }}</div>
          <div class="stat-hint">档案总数 {{ overview.totalResidents }}</div>
        </div>
        <div class="stat tone-sky">
          <div class="stat-label"><span class="stat-icon"><ZyIcon name="bed" :size="16" /></span>床位使用</div>
          <div class="stat-value">{{ overview.occupiedBeds }}<span class="unit">/{{ overview.totalBeds }}</span></div>
          <div class="stat-hint">空闲 {{ overview.freeBeds }} 张 · 使用率 {{ bedRate }}%</div>
        </div>
        <div class="stat tone-rose">
          <div class="stat-label"><span class="stat-icon"><ZyIcon name="clipboard" :size="16" /></span>今日任务</div>
          <div class="stat-value">{{ overview.todayTotalTasks }}</div>
          <div class="stat-hint">待执行 {{ overview.todayPendingTasks }} · 执行中 {{ overview.todayInProgressTasks }}</div>
        </div>
        <div class="stat rate-card">
          <div class="rate-head">
            <div class="stat-label"><span class="stat-icon light"><ZyIcon name="pulse" :size="16" /></span>今日完成率</div>
            <span class="rate-avg">已完成 {{ overview.todayCompletedTasks }} 项</span>
          </div>
          <div class="rate-body">
            <div class="rate-ring" :style="{ '--p': completionRate }">
              <span>{{ completionRate }}<i>%</i></span>
            </div>
            <div class="rate-side">
              <div class="rate-line"><span>执行中</span><b>{{ overview.todayInProgressTasks }}</b></div>
              <div class="rate-line"><span>已取消</span><b>{{ overview.todayCancelledTasks }}</b></div>
              <div class="rate-line"><span>护理员</span><b>{{ overview.caregiversCount }}</b></div>
            </div>
          </div>
        </div>
      </div>

      <div class="chart-grid" style="margin-top: 16px">
        <div class="panel">
          <div class="panel-head">
            <span>近 14 天护理任务趋势</span>
            <span class="head-chip">日均 {{ trendAvg }} 项</span>
          </div>
          <div class="panel-body"><div ref="trendRef" class="chart"></div></div>
        </div>
        <div class="panel">
          <div class="panel-head">
            <span>楼栋床位占用</span>
            <span class="head-chip soft">已占用 / 总数</span>
          </div>
          <div class="panel-body"><div ref="bedRef" class="chart"></div></div>
        </div>
      </div>

      <div class="panel note-panel">
        <div class="note-icon"><ZyIcon name="shield" :size="18" /></div>
        <div class="note-text">
          <b>{{ scopeChip }}</b>
          <span>管理员只看结构与配置，护理主管看全机构，护理员只看分配给本人负责的老人。</span>
        </div>
      </div>
    </template>
  </div>
</template>

<style scoped>
.chart { height: 268px; width: 100%; }

.head-chip {
  font-size: 11.5px; font-weight: 500; color: var(--zyyh-lilac-ink);
  background: var(--zyyh-lilac-soft); border-radius: 999px; padding: 4px 11px;
}
.head-chip.soft { color: var(--zyyh-muted); background: var(--zyyh-bg-2); }

/* 深色完成率卡 */
.rate-card {
  background: linear-gradient(155deg, #2a2735 0%, #17161c 100%);
  border: none;
  color: #fff;
}
.rate-card .stat-label { color: rgba(255, 255, 255, .78); }
.rate-card .stat-icon.light { background: rgba(255, 255, 255, .12); color: #cfc9ff; }
.rate-head { display: flex; align-items: center; justify-content: space-between; gap: 10px; }
.rate-avg { font-size: 11px; color: rgba(255, 255, 255, .55); }
.rate-body { display: flex; align-items: center; gap: 18px; margin-top: 14px; }
.rate-ring {
  --p: 0;
  width: 84px; height: 84px; border-radius: 50%; flex: none;
  display: grid; place-items: center;
  background:
    radial-gradient(closest-side, #17161c 78%, transparent 79%),
    conic-gradient(#b4a9ff calc(var(--p) * 1%), rgba(255, 255, 255, .12) 0);
}
.rate-ring span { font-size: 21px; font-weight: 650; letter-spacing: -.03em; font-variant-numeric: tabular-nums; }
.rate-ring i { font-size: 11px; font-style: normal; color: rgba(255, 255, 255, .6); margin-left: 1px; }
.rate-side { flex: 1; display: grid; gap: 7px; }
.rate-line { display: flex; justify-content: space-between; font-size: 11.5px; color: rgba(255, 255, 255, .6); }
.rate-line b { color: #fff; font-weight: 600; font-variant-numeric: tabular-nums; }

.note-panel {
  margin-top: 16px; display: flex; gap: 14px; align-items: center;
  padding: 16px 20px; border-radius: 20px;
}
.note-icon {
  width: 38px; height: 38px; border-radius: 13px; flex: none;
  display: grid; place-items: center;
  background: var(--zyyh-mint-soft); color: var(--zyyh-mint-ink);
}
.note-text { display: flex; flex-direction: column; gap: 2px; }
.note-text b { font-size: 13px; font-weight: 600; }
.note-text span { font-size: 12px; color: var(--zyyh-muted); }

@media (max-width: 1280px) {
  .stat-grid { grid-template-columns: repeat(2, 1fr); }
  .rate-card { grid-column: span 2; }
}
</style>
