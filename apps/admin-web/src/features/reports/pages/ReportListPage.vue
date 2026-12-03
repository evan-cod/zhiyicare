<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '@/stores/auth'
import ZyIcon from '@/shared/components/ZyIcon.vue'
import { residentsApi, type Resident } from '@/features/residents/api/residents'
import { reportsApi, type ReportListItem } from '../api/reports'

const auth = useAuthStore()
const router = useRouter()
const rows = ref<ReportListItem[]>([])
const total = ref(0)
const loading = ref(false)
const residents = ref<Resident[]>([])
const query = reactive({ residentId: undefined as number | undefined, reviewStatus: '', page: 1, size: 20 })
const createVisible = ref(false)
const createForm = reactive({ residentId: undefined as number | undefined, title: '' })

const executionLabel: Record<string, string> = {
  DRAFT: '草稿', SUBMITTING: '提交中', QUEUED: '排队中', RUNNING: '分析中',
  SUCCEEDED: '已分析', FAILED: '分析失败', NEEDS_INPUT: '待补充输入', CANCELLED: '已取消'
}
const reviewLabel: Record<string, string> = {
  NOT_READY: '不可审核', PENDING: '待审核', NEEDS_MORE_INPUT: '要求补充',
  CONFIRMED: '已确认', REJECTED: '已驳回'
}
const reviewType: Record<string, string> = {
  NOT_READY: 'info', PENDING: 'warning', NEEDS_MORE_INPUT: 'warning',
  CONFIRMED: 'success', REJECTED: 'danger'
}

async function load() {
  loading.value = true
  try {
    const result = await reportsApi.list(query)
    rows.value = result.items
    total.value = result.total
  } catch (e: any) {
    ElMessage.error(e?.message ?? '报告列表加载失败')
  } finally {
    loading.value = false
  }
}

async function openCreate() {
  createForm.residentId = undefined
  createForm.title = ''
  createVisible.value = true
  if (!residents.value.length) {
    residents.value = (await residentsApi.list({ status: 'ACTIVE', size: 100 })).items
  }
}

async function doCreate() {
  if (!createForm.residentId || !createForm.title.trim()) {
    ElMessage.warning('请选择老人并填写报告名称')
    return
  }
  try {
    const { id } = await reportsApi.create(createForm.residentId, createForm.title.trim())
    createVisible.value = false
    router.push(`/reports/${id}`)
  } catch (e: any) {
    ElMessage.error(e?.message ?? '创建失败')
  }
}

onMounted(load)
</script>

<template>
  <div class="page">
    <div class="page-head">
      <div>
        <h2 class="page-title">体检报告</h2>
        <div class="page-sub">
          AI 分析完成后由护理主管确认、驳回或要求补充资料；分析结果不会自动修改护理计划
        </div>
      </div>
      <el-button v-if="auth.can('report:create')" type="primary" @click="openCreate">
        <ZyIcon name="plus" :size="15" style="margin-right: 6px" />新建报告
      </el-button>
    </div>

    <div class="panel toolbar">
      <el-select v-model="query.reviewStatus" placeholder="全部审核状态" clearable style="width: 168px" @change="query.page = 1; load()">
        <el-option label="待审核" value="PENDING" />
        <el-option label="要求补充" value="NEEDS_MORE_INPUT" />
        <el-option label="已确认" value="CONFIRMED" />
        <el-option label="已驳回" value="REJECTED" />
      </el-select>
      <span class="count">共 {{ total }} 份</span>
    </div>

    <div class="panel table-panel">
      <el-table :data="rows" v-loading="loading" @row-click="(row: ReportListItem) => router.push(`/reports/${row.id}`)">
        <el-table-column label="报告名称" min-width="230">
          <template #default="{ row }">
            <div class="report-cell">
              <span class="report-icon"><ZyIcon name="file" :size="16" /></span>
              <div class="report-text">
                <span class="report-title">{{ row.title }}</span>
                <span class="report-sub">第 {{ row.currentRevision }} 版输入</span>
              </div>
            </div>
          </template>
        </el-table-column>
        <el-table-column prop="residentName" label="老人" width="110" />
        <el-table-column label="分析状态" width="128">
          <template #default="{ row }">
            <span class="exec-state" :class="{
              live: ['SUBMITTING', 'QUEUED', 'RUNNING'].includes(row.executionStatus),
              ok: row.executionStatus === 'SUCCEEDED',
              bad: row.executionStatus === 'FAILED'
            }">{{ executionLabel[row.executionStatus] ?? row.executionStatus }}</span>
          </template>
        </el-table-column>
        <el-table-column label="审核状态" width="112">
          <template #default="{ row }">
            <el-tag size="small" :type="reviewType[row.reviewStatus] as any">
              {{ reviewLabel[row.reviewStatus] ?? row.reviewStatus }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="updatedAt" label="更新时间" width="170">
          <template #default="{ row }"><span class="muted">{{ row.updatedAt?.replace('T', ' ') }}</span></template>
        </el-table-column>
      </el-table>
      <div class="pager">
        <el-pagination layout="total, prev, pager, next" :total="total" :page-size="query.size"
                       v-model:current-page="query.page" @current-change="load" />
      </div>
    </div>

    <el-dialog v-model="createVisible" title="新建报告" width="460px">
      <el-form label-width="86px">
        <el-form-item label="老人">
          <el-select v-model="createForm.residentId" filterable placeholder="选择老人" style="width: 100%">
            <el-option v-for="r in residents" :key="r.id" :label="`${r.name}（${r.residentNo}）`" :value="r.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="报告名称">
          <el-input v-model="createForm.title" placeholder="如 2026年12月体检报告" maxlength="128" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createVisible = false">取消</el-button>
        <el-button type="primary" @click="doCreate">创建</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.toolbar { display: flex; gap: 10px; align-items: center; padding: 12px 16px; margin-bottom: 14px; border-radius: 20px; }
.count { font-size: 12px; color: var(--zyyh-muted); }
.table-panel { padding: 6px 20px 4px; }

.report-cell { display: flex; align-items: center; gap: 11px; }
.report-icon {
  width: 34px; height: 34px; border-radius: 12px; flex: none;
  display: grid; place-items: center;
  background: var(--zyyh-lilac-soft); color: var(--zyyh-lilac-ink);
}
.report-text { display: flex; flex-direction: column; line-height: 1.3; }
.report-title { font-weight: 600; color: var(--zyyh-ink); }
.report-sub { font-size: 11.5px; color: var(--zyyh-muted); }

.exec-state { display: inline-flex; align-items: center; gap: 6px; font-size: 12.5px; color: var(--zyyh-ink-2); }
.exec-state::before { content: ''; width: 6px; height: 6px; border-radius: 50%; background: var(--zyyh-faint); }
.exec-state.ok::before { background: #3d9c78; }
.exec-state.bad::before { background: var(--zyyh-danger); }
.exec-state.live::before { background: #d9a24a; animation: pulse-dot 1.4s ease-in-out infinite; }

@keyframes pulse-dot {
  0%, 100% { box-shadow: 0 0 0 0 rgba(217, 162, 74, .5); }
  50% { box-shadow: 0 0 0 4px rgba(217, 162, 74, 0); }
}

.muted { color: var(--zyyh-muted); font-size: 12px; font-variant-numeric: tabular-nums; }
:deep(.el-table__row) { cursor: pointer; }
</style>
