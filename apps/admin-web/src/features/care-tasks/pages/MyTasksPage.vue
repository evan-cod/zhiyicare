<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import ZyIcon from '@/shared/components/ZyIcon.vue'
import { careTasksApi, type TaskDetail, type TaskView } from '../api/careTasks'
import TaskActionDialog from '../components/TaskActionDialog.vue'

const today = new Date().toISOString().slice(0, 10)
const query = reactive({ date: today, status: '' })
const tasks = ref<TaskView[]>([])
const loading = ref(false)
const actionVisible = ref(false)
const actionTask = ref<TaskView | null>(null)
const detailVisible = ref(false)
const detail = ref<TaskDetail | null>(null)

const statusMeta: Record<string, { label: string; type: string }> = {
  PENDING: { label: '待执行', type: 'info' },
  IN_PROGRESS: { label: '执行中', type: 'warning' },
  COMPLETED: { label: '已完成', type: 'success' },
  CANCELLED: { label: '已取消', type: 'danger' }
}

const groups = computed(() => {
  const map = new Map<string, TaskView[]>()
  tasks.value.forEach((t) => {
    const arr = map.get(t.windowStart) ?? []
    arr.push(t)
    map.set(t.windowStart, arr)
  })
  return [...map.entries()].sort(([a], [b]) => a.localeCompare(b))
})

const mineStats = computed(() => {
  const done = tasks.value.filter((t) => t.status === 'COMPLETED').length
  const todo = tasks.value.filter((t) => t.status === 'PENDING').length
  const doing = tasks.value.filter((t) => t.status === 'IN_PROGRESS').length
  return { done, todo, doing, total: tasks.value.length }
})

const progressPct = computed(() => (mineStats.value.total ? Math.round((mineStats.value.done / mineStats.value.total) * 100) : 0))

async function load() {
  loading.value = true
  try {
    const result = await careTasksApi.list({ date: query.date, status: query.status || undefined, size: 100 })
    tasks.value = result.items
  } catch (e: any) {
    ElMessage.error(e?.message ?? '任务加载失败')
  } finally {
    loading.value = false
  }
}

function openAction(task: TaskView) {
  actionTask.value = task
  actionVisible.value = true
}

async function showDetail(task: TaskView) {
  try {
    detail.value = await careTasksApi.detail(task.id)
    detailVisible.value = true
  } catch (e: any) {
    ElMessage.error(e?.message ?? '加载明细失败')
  }
}

onMounted(load)
</script>

<template>
  <div class="page">
    <div class="page-head">
      <div>
        <h2 class="page-title">我的任务</h2>
        <div class="page-sub">按执行时间排序，完成前请如实填写结果与说明</div>
      </div>
      <el-button :loading="loading" @click="load">
        <ZyIcon name="refresh" :size="15" style="margin-right: 6px" />刷新
      </el-button>
    </div>

    <div class="panel mybar">
      <div class="mybar-left">
        <el-date-picker v-model="query.date" type="date" value-format="YYYY-MM-DD" style="width: 150px" @change="load" />
        <el-select v-model="query.status" placeholder="全部状态" clearable style="width: 138px" @change="load">
          <el-option label="待执行" value="PENDING" />
          <el-option label="执行中" value="IN_PROGRESS" />
          <el-option label="已完成" value="COMPLETED" />
        </el-select>
      </div>
      <div class="mybar-right">
        <div class="mybar-nums">
          <span><b>{{ mineStats.todo }}</b>待执行</span>
          <span><b>{{ mineStats.doing }}</b>执行中</span>
          <span><b>{{ mineStats.done }}</b>已完成</span>
        </div>
        <div class="mini-ring" :style="{ '--p': progressPct }"><span>{{ progressPct }}%</span></div>
      </div>
    </div>

    <el-empty v-if="!loading && !tasks.length" description="当天没有分配给你的任务" />

    <div v-loading="loading" class="timeline">
      <div v-for="[slot, group] in groups" :key="slot" class="slot-group">
        <div class="slot-rail">
          <span class="slot-time">{{ slot.slice(11, 16) }}</span>
          <span class="rail-line" />
        </div>
        <div class="slot-tasks">
          <div v-for="task in group" :key="task.id" class="task" :class="task.status.toLowerCase()">
            <div class="task-main">
              <div class="task-title">
                <span class="task-resident">{{ task.residentName }}</span>
                <span class="task-dot">·</span>
                <span>{{ task.careItemName }}</span>
              </div>
              <div class="task-meta">
                <el-tag size="small" :type="statusMeta[task.status]?.type as any">{{ statusMeta[task.status]?.label }}</el-tag>
                <span class="muted">{{ task.windowStart.slice(11, 16) }} – {{ task.windowEnd.slice(11, 16) }}</span>
              </div>
            </div>
            <div class="task-actions">
              <el-button v-if="task.status === 'PENDING'" size="small" type="primary" @click="openAction(task)">执行</el-button>
              <el-button v-if="task.status === 'IN_PROGRESS'" size="small" type="primary" @click="openAction(task)">完成</el-button>
              <el-button size="small" link @click="showDetail(task)">记录</el-button>
            </div>
          </div>
        </div>
      </div>
    </div>

    <TaskActionDialog v-model="actionVisible" :task="actionTask" @done="load" />

    <el-drawer v-model="detailVisible" title="任务执行记录" size="420px">
      <template v-if="detail">
        <div class="detail-title">{{ detail.task.residentName }} · {{ detail.task.careItemName }}</div>
        <el-timeline style="padding-left: 4px; margin-top: 18px">
          <el-timeline-item v-for="record in detail.records" :key="record.id"
                            :timestamp="record.occurredAt?.replace('T', ' ')" placement="top">
            <div class="record-action">{{ record.action }}</div>
            <div class="muted">{{ record.operatorName }}<template v-if="record.result"> · {{ record.result }}</template></div>
            <div v-if="record.note" class="record-note">{{ record.note }}</div>
          </el-timeline-item>
        </el-timeline>
      </template>
    </el-drawer>
  </div>
</template>

<style scoped>
.mybar {
  display: flex; align-items: center; justify-content: space-between; gap: 16px;
  padding: 13px 18px; margin-bottom: 18px; border-radius: 20px; flex-wrap: wrap;
}
.mybar-left { display: flex; gap: 10px; }
.mybar-right { display: flex; align-items: center; gap: 18px; }
.mybar-nums { display: flex; gap: 16px; }
.mybar-nums span { display: flex; flex-direction: column; font-size: 11px; color: var(--zyyh-muted); line-height: 1.3; }
.mybar-nums b { font-size: 17px; font-weight: 650; color: var(--zyyh-ink); font-variant-numeric: tabular-nums; }
.mini-ring {
  --p: 0;
  width: 48px; height: 48px; border-radius: 50%; display: grid; place-items: center;
  background:
    radial-gradient(closest-side, #fff 76%, transparent 78%),
    conic-gradient(#5c51d0 calc(var(--p) * 1%), #ece9f8 0);
}
.mini-ring span { font-size: 10.5px; font-weight: 650; }

.timeline { display: grid; gap: 4px; }
.slot-group { display: grid; grid-template-columns: 58px 1fr; gap: 14px; }
.slot-rail { display: flex; flex-direction: column; align-items: center; padding-top: 12px; }
.slot-time { font-size: 12.5px; font-weight: 600; color: var(--zyyh-ink-2); font-variant-numeric: tabular-nums; }
.rail-line { flex: 1; width: 1px; background: var(--zyyh-line); margin-top: 8px; min-height: 14px; }
.slot-tasks { display: grid; gap: 8px; padding-bottom: 10px; }

.task {
  background: #fff; border: 1px solid rgba(255, 255, 255, .9);
  border-left: 3px solid #d4cfeb; border-radius: 18px;
  padding: 13px 16px; display: flex; justify-content: space-between; align-items: center; gap: 12px;
  box-shadow: 0 1px 2px rgba(23, 22, 28, .03);
  transition: box-shadow .16s var(--zyyh-ease), transform .16s var(--zyyh-ease);
}
.task:hover { transform: translateY(-1px); box-shadow: 0 14px 26px -20px rgba(44, 36, 96, .5); }
.task.pending { border-left-color: #b9a9e8; }
.task.in_progress { border-left-color: #d9a24a; background: #fffdf8; }
.task.completed { border-left-color: #3d9c78; background: #fbfefc; }
.task.cancelled { opacity: .6; }

.task-title { font-weight: 550; font-size: 13.5px; }
.task-resident { font-weight: 650; }
.task-dot { color: var(--zyyh-faint); margin: 0 5px; }
.task-meta { display: flex; gap: 10px; align-items: center; margin-top: 6px; }
.task-actions { display: flex; gap: 4px; align-items: center; flex: none; }

.muted { color: var(--zyyh-muted); font-size: 12px; }
.detail-title { font-weight: 650; font-size: 15px; }
.record-action { font-weight: 550; }
.record-note { margin-top: 4px; font-size: 13px; color: var(--zyyh-ink-2); background: var(--zyyh-bg-2); border-radius: 10px; padding: 8px 10px; }

@media (max-width: 720px) {
  .mybar { padding: 12px; gap: 12px; }
  .mybar-left { flex-wrap: wrap; width: 100%; }
  .mybar-left :deep(.el-date-editor) { width: 100% !important; }
  .mybar-right { width: 100%; justify-content: space-between; }
  .slot-group { grid-template-columns: 42px 1fr; gap: 8px; }
  .slot-time { font-size: 11.5px; }
  .task { flex-direction: column; align-items: stretch; gap: 8px; padding: 12px 14px; }
  .task-meta { flex-wrap: wrap; gap: 6px 10px; }
  .task-actions { justify-content: flex-end; }
}
</style>
