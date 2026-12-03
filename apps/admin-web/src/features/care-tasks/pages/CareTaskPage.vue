<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import ZyIcon from '@/shared/components/ZyIcon.vue'
import { careTasksApi, type TaskView } from '../api/careTasks'
import { residentsApi, type Caregiver } from '@/features/residents/api/residents'

const today = new Date().toISOString().slice(0, 10)
const query = reactive({ date: today, status: '', page: 1, size: 30 })
const tasks = ref<TaskView[]>([])
const total = ref(0)
const loading = ref(false)
const caregivers = ref<Caregiver[]>([])

const statusMeta: Record<string, { label: string; type: string }> = {
  PENDING: { label: '待执行', type: 'info' },
  IN_PROGRESS: { label: '执行中', type: 'warning' },
  COMPLETED: { label: '已完成', type: 'success' },
  CANCELLED: { label: '已取消', type: 'danger' }
}

/** 当日执行进度，给顶部横条用 */
const dayStats = computed(() => {
  const s = { total: tasks.value.length, completion: 0, pending: 0, progress: 0, cancelled: 0 }
  tasks.value.forEach((t) => {
    if (t.status === 'COMPLETED') s.completion++
    else if (t.status === 'PENDING') s.pending++
    else if (t.status === 'IN_PROGRESS') s.progress++
    else if (t.status === 'CANCELLED') s.cancelled++
  })
  return s
})

const completionPct = computed(() => {
  if (!dayStats.value.total) return 0
  return Math.round((dayStats.value.completion / dayStats.value.total) * 100)
})

async function load() {
  loading.value = true
  try {
    const result = await careTasksApi.list({
      date: query.date, status: query.status || undefined, page: query.page, size: query.size
    })
    tasks.value = result.items
    total.value = result.total
  } catch (e: any) {
    ElMessage.error(e?.message ?? '任务加载失败')
  } finally {
    loading.value = false
  }
}

async function cancel(task: TaskView) {
  let reason = ''
  try {
    const result = await ElMessageBox.prompt('取消原因（可选）', '取消任务', { inputPlaceholder: '如：老人外出' })
    reason = result.value
  } catch {
    return
  }
  try {
    await careTasksApi.cancel(task.id, reason || undefined)
    ElMessage.success('已取消')
    load()
  } catch (e: any) {
    ElMessage.error(e?.message ?? '取消失败')
  }
}

async function reopen(task: TaskView) {
  try {
    await careTasksApi.reopen(task.id)
    ElMessage.success('已重开为待执行')
    load()
  } catch (e: any) {
    ElMessage.error(e?.message ?? '重开失败')
  }
}

async function reassign(task: TaskView) {
  try {
    const result = await ElMessageBox.prompt(
      `当前责任人：${task.assigneeName ?? '未分配'}。请输入护理员账号或从下方列表选择（按 ID 指定）`,
      '改派任务',
      { inputPlaceholder: `可选 ID：${caregivers.value.map((c) => `${c.id}=${c.displayName}`).join('，')}` }
    )
    const assigneeId = Number(result.value)
    if (!assigneeId) throw new Error('请输入有效的护理员 ID')
    await careTasksApi.reassign(task.id, assigneeId)
    ElMessage.success('已改派')
    load()
  } catch (e: any) {
    if (e?.message && e.message !== 'cancel') ElMessage.error(e.message)
  }
}

onMounted(async () => {
  await load()
  caregivers.value = await residentsApi.caregivers().catch(() => [])
})
</script>

<template>
  <div class="page">
    <div class="page-head">
      <div>
        <h2 class="page-title">护理任务</h2>
        <div class="page-sub">按日查看全机构任务执行情况</div>
      </div>
      <el-button :loading="loading" @click="load">
        <ZyIcon name="refresh" :size="15" style="margin-right: 6px" />刷新
      </el-button>
    </div>

    <div class="panel daybar">
      <div class="daybar-filter">
        <el-date-picker v-model="query.date" type="date" value-format="YYYY-MM-DD" style="width: 150px" @change="query.page = 1; load()" />
        <el-select v-model="query.status" placeholder="全部状态" clearable style="width: 138px" @change="query.page = 1; load()">
          <el-option label="待执行" value="PENDING" />
          <el-option label="执行中" value="IN_PROGRESS" />
          <el-option label="已完成" value="COMPLETED" />
          <el-option label="已取消" value="CANCELLED" />
        </el-select>
      </div>

      <div class="daybar-stats">
        <div class="daybar-part">
          <span class="part-label">完成率</span>
          <span class="part-num">{{ completionPct }}%</span>
        </div>
        <div class="day-track">
          <span class="seg done" :style="{ width: completionPct + '%' }" />
        </div>
        <div class="day-legend">
          <span><i class="lg done" />已完成 {{ dayStats.completion }}</span>
          <span><i class="lg progress" />执行中 {{ dayStats.progress }}</span>
          <span><i class="lg pending" />待执行 {{ dayStats.pending }}</span>
          <span><i class="lg cancelled" />已取消 {{ dayStats.cancelled }}</span>
        </div>
      </div>
    </div>

    <div class="panel table-panel">
      <el-table :data="tasks" v-loading="loading" size="default">
        <el-table-column label="执行时间" width="100">
          <template #default="{ row }">
            <span class="time-pill">{{ row.windowStart.slice(11, 16) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="老人" width="104">
          <template #default="{ row }"><span class="resident-name">{{ row.residentName }}</span></template>
        </el-table-column>
        <el-table-column prop="careItemName" label="护理项目" min-width="150" />
        <el-table-column label="责任人" width="124">
          <template #default="{ row }">{{ row.assigneeName ?? '未分配' }}</template>
        </el-table-column>
        <el-table-column label="状态" width="104">
          <template #default="{ row }">
            <el-tag size="small" :type="statusMeta[row.status]?.type as any">{{ statusMeta[row.status]?.label }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="190" align="right">
          <template #default="{ row }">
            <el-button v-if="row.status === 'PENDING' || row.status === 'IN_PROGRESS'" link type="primary" @click="cancel(row)">取消</el-button>
            <el-button v-if="row.status === 'CANCELLED'" link type="primary" @click="reopen(row)">重开</el-button>
            <el-button v-if="row.status !== 'COMPLETED'" link @click="reassign(row)">改派</el-button>
          </template>
        </el-table-column>
      </el-table>
      <div class="pager">
        <el-pagination layout="total, prev, pager, next" :total="total" :page-size="query.size"
                       v-model:current-page="query.page" @current-change="load" />
      </div>
    </div>
  </div>
</template>

<style scoped>
.daybar { padding: 14px 18px; margin-bottom: 14px; border-radius: 20px; display: grid; gap: 14px; }
.daybar-filter { display: flex; gap: 10px; align-items: center; }
.daybar-stats { display: flex; align-items: center; gap: 16px; flex-wrap: wrap; }
.daybar-part { display: flex; align-items: baseline; gap: 6px; }
.part-label { font-size: 12px; color: var(--zyyh-muted); }
.part-num { font-size: 18px; font-weight: 650; letter-spacing: -.02em; font-variant-numeric: tabular-nums; }

.day-track { flex: 1; min-width: 160px; height: 8px; border-radius: 999px; background: var(--zyyh-bg-2); overflow: hidden; }
.seg { display: block; height: 100%; border-radius: 999px; background: linear-gradient(90deg, #8a7ff0, #5c51d0); transition: width .4s var(--zyyh-ease); }

.day-legend { display: flex; gap: 14px; flex-wrap: wrap; }
.day-legend span { display: inline-flex; align-items: center; gap: 6px; font-size: 11.5px; color: var(--zyyh-muted); font-variant-numeric: tabular-nums; }
.lg { width: 7px; height: 7px; border-radius: 50%; display: inline-block; }
.lg.done { background: #5c51d0; }
.lg.progress { background: #d9a24a; }
.lg.pending { background: #a9b6d6; }
.lg.cancelled { background: #c4b6ae; }

.table-panel { padding: 4px 20px 2px; }
.time-pill {
  font-size: 12px; font-weight: 550; font-variant-numeric: tabular-nums;
  background: var(--zyyh-lilac-soft); color: var(--zyyh-lilac-ink);
  border-radius: 8px; padding: 3px 8px;
}
.resident-name { font-weight: 600; }
</style>
