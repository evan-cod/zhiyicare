<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { residentsApi, type Resident } from '@/features/residents/api/residents'
import ZyIcon from '@/shared/components/ZyIcon.vue'
import { carePlansApi, type CareItem, type CarePlan, type PlanItem } from '../api/carePlans'
import { careTasksApi, type BatchResponse } from '@/features/care-tasks/api/careTasks'

const residents = ref<Resident[]>([])
const selectedResident = ref<number | null>(null)
const plans = ref<CarePlan[]>([])
const careItems = ref<CareItem[]>([])
const loading = ref(false)

const createVisible = ref(false)
const saving = ref(false)
const form = reactive({
  startDate: '',
  endDate: '',
  note: '',
  items: [] as PlanItem[]
})

const generateVisible = ref(false)
const generateForm = reactive({ planId: null as number | null, fromDate: '', toDate: '' })
const batchResult = ref<BatchResponse | null>(null)
const generating = ref(false)

const statusLabel: Record<string, string> = { DRAFT: '草稿', ACTIVE: '已发布', ARCHIVED: '已归档' }
const statusType: Record<string, string> = { DRAFT: 'info', ACTIVE: 'success', ARCHIVED: 'warning' }
const statusTone: Record<string, string> = { DRAFT: 'draft', ACTIVE: 'active', ARCHIVED: 'archived' }

async function loadResidents() {
  try {
    const result = await residentsApi.list({ status: 'ACTIVE', size: 100 })
    residents.value = result.items
    if (!selectedResident.value && residents.value.length) {
      // 优先选中已有计划的老人，避免打开页面就是空状态
      const probe = await Promise.all(
        residents.value.map((r) => carePlansApi.byResident(r.id).then((list) => ({ id: r.id, count: list.length })).catch(() => ({ id: r.id, count: 0 })))
      )
      const candidate = probe.find((x) => x.count > 0) ?? probe[0]
      selectedResident.value = candidate?.id ?? null
    }
  } catch (e: any) {
    ElMessage.error(e?.message ?? '老人列表加载失败')
  }
}

async function loadPlans() {
  if (!selectedResident.value) return
  loading.value = true
  try {
    plans.value = await carePlansApi.byResident(selectedResident.value)
  } catch (e: any) {
    ElMessage.error(e?.message ?? '计划加载失败')
  } finally {
    loading.value = false
  }
}

function openCreate() {
  form.startDate = new Date().toISOString().slice(0, 10)
  form.endDate = ''
  form.note = ''
  form.items = [blankItem()]
  createVisible.value = true
}

function blankItem(): PlanItem {
  return { careItemId: careItems.value[0]?.id ?? 0, frequency: '每日一次', timeSlots: '08:00', assigneeId: null }
}

async function submitPlan() {
  if (!selectedResident.value) return
  if (!form.items.length) return ElMessage.warning('至少一个护理项目')
  saving.value = true
  try {
    await carePlansApi.create({
      residentId: selectedResident.value,
      startDate: form.startDate,
      endDate: form.endDate || undefined,
      note: form.note || undefined,
      items: form.items.map((i) => ({
        careItemId: i.careItemId, frequency: i.frequency, timeSlots: i.timeSlots,
        assigneeId: i.assigneeId ?? undefined
      }))
    })
    ElMessage.success('草稿已创建')
    createVisible.value = false
    loadPlans()
  } catch (e: any) {
    ElMessage.error(e?.message ?? '创建失败')
  } finally {
    saving.value = false
  }
}

async function publish(plan: CarePlan) {
  try {
    await ElMessageBox.confirm('发布后同老人其它已发布计划将归档，确认继续？', '发布计划')
    await carePlansApi.publish(plan.id)
    ElMessage.success('已发布')
    loadPlans()
  } catch (e: any) {
    if (e !== 'cancel') ElMessage.error(e?.message ?? '发布失败')
  }
}

function openGenerate(plan: CarePlan) {
  generateForm.planId = plan.id
  const today = new Date().toISOString().slice(0, 10)
  generateForm.fromDate = today
  const next = new Date()
  next.setDate(next.getDate() + 6)
  generateForm.toDate = next.toISOString().slice(0, 10)
  batchResult.value = null
  generateVisible.value = true
}

async function doGenerate() {
  if (!generateForm.planId) return
  generating.value = true
  batchResult.value = null
  try {
    batchResult.value = await careTasksApi.batch(generateForm.planId, generateForm.fromDate, generateForm.toDate)
    const r = batchResult.value
    if (r.totalFailed === 0) {
      ElMessage.success(`生成完成：新建 ${r.totalCreated}，已存在 ${r.totalExisting}`)
    } else {
      ElMessage.warning(`部分完成：新建 ${r.totalCreated}，已存在 ${r.totalExisting}，失败 ${r.totalFailed}`)
    }
  } catch (e: any) {
    ElMessage.error(e?.message ?? '生成失败')
  } finally {
    generating.value = false
  }
}

watch(selectedResident, loadPlans)
onMounted(async () => {
  careItems.value = await carePlansApi.items().catch(() => [])
  await loadResidents()
})
</script>

<template>
  <div class="page">
    <div class="page-head">
      <div>
        <h2 class="page-title">护理计划</h2>
        <div class="page-sub">发布后可成批生成护理任务；已发布计划修改请新建版本</div>
      </div>
      <el-button type="primary" :disabled="!selectedResident" @click="openCreate">
        <ZyIcon name="plus" :size="15" style="margin-right: 6px" />新建计划
      </el-button>
    </div>

    <div class="panel picker">
      <span class="picker-label">护理对象</span>
      <el-select v-model="selectedResident" filterable placeholder="选择老人" style="width: 280px">
        <el-option v-for="r in residents" :key="r.id" :label="`${r.name}（${r.residentNo}）`" :value="r.id" />
      </el-select>
      <span class="picker-count" v-if="plans.length">{{ plans.length }} 个版本</span>
      <el-button @click="loadPlans" style="margin-left: auto">
        <ZyIcon name="refresh" :size="15" style="margin-right: 6px" />刷新
      </el-button>
    </div>

    <el-empty v-if="!loading && !plans.length" description="该老人还没有护理计划" />

    <div class="plan-list" v-loading="loading">
      <div v-for="plan in plans" :key="plan.id" class="panel plan" :class="statusTone[plan.status]">
        <div class="plan-head">
          <div class="plan-head-left">
            <span class="version-badge">第 {{ plan.versionNo }} 版</span>
            <el-tag size="small" :type="statusType[plan.status] as any">{{ statusLabel[plan.status] }}</el-tag>
            <span class="plan-range">{{ plan.startDate }} 至 {{ plan.endDate ?? '长期' }}</span>
          </div>
          <div class="plan-actions">
            <el-button v-if="plan.status === 'DRAFT'" size="small" type="primary" @click="publish(plan)">发布</el-button>
            <el-button v-if="plan.status === 'ACTIVE'" size="small" type="primary" @click="openGenerate(plan)">生成任务</el-button>
          </div>
        </div>
        <el-table :data="plan.items" size="small">
          <el-table-column prop="careItemName" label="护理项目" min-width="140" />
          <el-table-column prop="frequency" label="频次" min-width="110" />
          <el-table-column prop="timeSlots" label="执行时间" min-width="140" />
          <el-table-column label="负责人" min-width="120">
            <template #default="{ row }">{{ row.assigneeName ?? '未指定' }}</template>
          </el-table-column>
          <el-table-column prop="note" label="备注" min-width="140" />
        </el-table>
      </div>
    </div>

    <el-dialog v-model="createVisible" title="新建护理计划" width="720px">
      <el-form label-width="86px">
        <el-row :gutter="16">
          <el-col :span="8">
            <el-form-item label="开始日期">
              <el-date-picker v-model="form.startDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="结束日期">
              <el-date-picker v-model="form.endDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="备注"><el-input v-model="form.note" /></el-form-item>
          </el-col>
        </el-row>
      </el-form>

      <div class="items-head">
        <span>护理项目</span>
        <el-button size="small" @click="form.items.push(blankItem())">添加项目</el-button>
      </div>
      <div v-for="(item, index) in form.items" :key="index" class="item-row">
        <el-select v-model="item.careItemId" placeholder="项目" style="width: 190px">
          <el-option v-for="ci in careItems" :key="ci.id" :label="ci.name" :value="ci.id" />
        </el-select>
        <el-input v-model="item.frequency" placeholder="频次，如每日两次" style="width: 150px" />
        <el-input v-model="item.timeSlots" placeholder="时间，如 08:00,20:00" style="width: 190px" />
        <el-button link type="danger" @click="form.items.splice(index, 1)">删除</el-button>
      </div>

      <template #footer>
        <el-button @click="createVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submitPlan">保存草稿</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="generateVisible" title="生成护理任务" width="560px">
      <el-form label-width="86px">
        <el-form-item label="开始日期">
          <el-date-picker v-model="generateForm.fromDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
        </el-form-item>
        <el-form-item label="结束日期">
          <el-date-picker v-model="generateForm.toDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
        </el-form-item>
      </el-form>
      <div v-if="batchResult" class="batch-result">
        <div class="batch-summary">
          新建 <b>{{ batchResult.totalCreated }}</b>，已存在 <b>{{ batchResult.totalExisting }}</b>，
          失败 <b :class="{ bad: batchResult.totalFailed }">{{ batchResult.totalFailed }}</b>
        </div>
        <el-table :data="batchResult.results" size="small">
          <el-table-column prop="residentName" label="老人" />
          <el-table-column prop="created" label="新建" width="70" />
          <el-table-column prop="existing" label="已存在" width="80" />
          <el-table-column prop="failed" label="失败" width="70" />
          <el-table-column prop="message" label="说明" />
        </el-table>
      </div>
      <template #footer>
        <el-button @click="generateVisible = false">关闭</el-button>
        <el-button type="primary" :loading="generating" @click="doGenerate">开始生成</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.picker {
  display: flex; align-items: center; gap: 12px;
  padding: 12px 16px; margin-bottom: 16px; border-radius: 20px;
}
.picker-label { font-size: 12.5px; color: var(--zyyh-muted); }
.picker-count { font-size: 11.5px; color: var(--zyyh-lilac-ink); background: var(--zyyh-lilac-soft); border-radius: 999px; padding: 4px 11px; }

.plan-list { display: grid; gap: 14px; }
.plan { padding: 4px 20px 8px; position: relative; overflow: hidden; }
.plan::before {
  content: ''; position: absolute; left: 0; top: 18px; bottom: 18px; width: 3px; border-radius: 0 3px 3px 0;
  background: var(--zyyh-line);
}
.plan.active::before { background: linear-gradient(#7d72e8, #5c51d0); }
.plan.draft::before { background: #cfc9e2; }
.plan.archived::before { background: #e6dccd; }

.plan-head {
  display: flex; align-items: center; justify-content: space-between; gap: 12px;
  padding: 14px 0 8px;
}
.plan-head-left { display: flex; gap: 10px; align-items: center; }
.version-badge { font-size: 14px; font-weight: 650; letter-spacing: -.01em; }
.plan-range { color: var(--zyyh-muted); font-size: 11.5px; font-variant-numeric: tabular-nums; }
.plan-actions { display: flex; gap: 6px; }

.items-head { display: flex; justify-content: space-between; align-items: center; margin: 6px 0 10px; font-weight: 600; font-size: 13px; }
.item-row { display: flex; gap: 8px; align-items: center; margin-bottom: 8px; }
.batch-result { margin-top: 8px; }
.batch-summary { font-size: 13px; margin-bottom: 8px; }
.bad { color: var(--zyyh-danger); }
</style>
