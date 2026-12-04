<script setup lang="ts">
import { computed } from 'vue'
import { useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import { useReportList } from '@/features/reports/composables/useReportList'
import { executionStatus, reviewStatus } from '@/shared/constants/status'
import { formatDateTime } from '@/shared/types'
import UiIcon from '@/ui/components/UiIcon.vue'
import UiModal from '@/ui/components/UiModal.vue'
import UiStatus from '@/ui/components/UiStatus.vue'
const router = useRouter(),
  auth = useAuthStore()
const {
  rows,
  total,
  totalPages,
  loading,
  listError,
  query,
  createVisible,
  creating,
  createError,
  createForm,
  residents,
  residentsLoading,
  residentsError,
  load,
  setReviewStatus,
  goToPage,
  loadResidents,
  openCreate,
  closeCreate,
  createReport
} = useReportList()
const currentPending = computed(() => rows.value.filter((r) => r.reviewStatus === 'PENDING').length)
async function create() {
  const id = await createReport()
  if (id) await router?.push(`/reports/${id}`)
}
</script>
<template>
  <div class="page-stack">
    <header class="page-heading">
      <div>
        <h1>体检报告</h1>
        <p>管理体检资料、分析进度与人工审核。</p>
      </div>
      <div class="toolbar">
        <button class="btn" :disabled="loading" @click="load"><UiIcon name="refresh" />刷新</button
        ><button v-if="auth.can('report:create')" class="btn primary" @click="openCreate">
          <UiIcon name="plus" />新建报告
        </button>
      </div>
    </header>
    <section class="report-intro" aria-label="报告统计">
      <div class="intro-stat">
        <strong>{{ loading || listError ? '—' : total }}</strong><span>符合筛选的报告</span>
      </div>
      <div class="intro-stat">
        <strong>{{ loading || listError ? '—' : currentPending }}</strong><span>当前页待审核</span>
      </div>
    </section>
    <section class="panel report-register">
      <div class="panel-head">
        <div>
          <h2>报告登记簿</h2>
        </div>
        <label class="report-filter"
          ><UiIcon name="filter" :size="17" /><select
            :value="query.reviewStatus"
            aria-label="按审核状态筛选报告"
            @change="setReviewStatus(($event.target as HTMLSelectElement).value)"
          >
            <option value="">全部审核状态</option>
            <option v-for="(status, key) in reviewStatus" :key="key" :value="key">{{ status.label }}</option>
          </select></label
        >
      </div>
      <div v-if="listError" class="error-state" role="alert">
        {{ listError }}<button class="btn small" @click="load">重新加载</button>
      </div>
      <div v-else-if="loading && !rows.length" class="empty-state">正在加载体检报告…</div>
      <div v-else-if="!rows.length" class="empty-state">
        <UiIcon name="file" :size="42" />
        <h3>还没有体检报告</h3>
        <p>创建报告，关联老人并补充体检资料。</p>
        <button v-if="auth.can('report:create')" class="btn primary" @click="openCreate">新建报告</button>
      </div>
      <div v-else class="table-wrap">
        <table>
          <thead>
            <tr>
              <th>报告名称</th>
              <th>所属老人</th>
              <th>分析进度</th>
              <th>人工审核</th>
              <th>更新时间</th>
              <th></th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="row in rows" :key="row.id">
              <td>
                <RouterLink
                  class="report-cell"
                  :to="`/reports/${row.id}`"
                  :aria-label="`查看报告：${row.title}，第 ${row.currentRevision} 版输入`"
                  ><span class="report-symbol"><UiIcon name="file" /></span
                  ><span
                    ><strong>{{ row.title }}</strong
                    ><small>第 {{ row.currentRevision }} 版输入</small></span
                  ></RouterLink
                >
              </td>
              <td>
                <RouterLink class="resident-link" :to="`/residents/${row.residentId}`">{{
                  row.residentName || `老人 #${row.residentId}`
                }}</RouterLink>
              </td>
              <td><UiStatus :value="row.executionStatus" :map="executionStatus" /></td>
              <td><UiStatus :value="row.reviewStatus" :map="reviewStatus" /></td>
              <td class="muted">{{ formatDateTime(row.updatedAt) }}</td>
              <td>
                <RouterLink :to="`/reports/${row.id}`" class="btn icon-btn small" :aria-label="`打开${row.title}`"
                  ><UiIcon name="arrow-up-right" :size="18"
                /></RouterLink>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <footer class="pagination">
        <span class="muted">共 {{ total }} 份 · 第 {{ query.page }} / {{ totalPages }} 页</span
        ><button class="btn small" :disabled="query.page <= 1 || loading" @click="goToPage(query.page - 1)">
          上一页</button
        ><button class="btn small" :disabled="query.page >= totalPages || loading" @click="goToPage(query.page + 1)">
          下一页
        </button>
      </footer>
    </section>
    <UiModal :open="createVisible" title="新建体检报告" width="560px" @close="closeCreate"
      ><form class="page-stack" @submit.prevent="create">
        <p class="muted">先关联老人，再上传报告、填写原文或录入指标。</p>
        <label class="field"
          >所属老人<select
            v-model="createForm.residentId"
            aria-label="选择报告所属老人"
            :disabled="residentsLoading || creating"
          >
            <option :value="undefined">{{ residentsLoading ? '正在加载老人…' : '请选择老人' }}</option>
            <option v-for="resident in residents" :key="resident.id" :value="resident.id">
              {{ resident.name }}（{{ resident.residentNo }}）
            </option>
          </select></label
        >
        <div v-if="residentsError" class="resident-load-error error-state" role="alert">
          {{ residentsError }}<button type="button" class="btn small" @click="loadResidents">重试</button>
        </div>
        <label class="field"
          >报告名称<input
            id="new-report-title"
            v-model="createForm.title"
            maxlength="128"
            placeholder="例如：十二月常规体检"
            :disabled="creating"
        /></label>
        <p v-if="createError" class="error-state" role="alert">{{ createError }}</p>
        <div class="modal-actions">
          <button class="btn" type="button" :disabled="creating" @click="closeCreate">取消</button
          ><button
            class="btn primary"
            :disabled="
              creating || residentsLoading || !!residentsError || !createForm.residentId || !createForm.title.trim()
            "
          >
            {{ creating ? '正在创建…' : '创建报告' }}
          </button>
        </div>
      </form></UiModal
    >
  </div>
</template>
<style scoped>
.page-stack {
  gap: 16px;
}
.report-intro {
  display: flex;
  align-items: center;
  gap: 30px;
  padding: 14px 20px;
  border-radius: 16px;
  background: var(--ui-surface);
  border: 1px solid var(--ui-border);
}
.intro-stat {
  display: flex;
  align-items: baseline;
  gap: 10px;
}
.intro-stat + .intro-stat {
  padding-left: 30px;
  border-left: 1px solid var(--ui-border);
}
.intro-stat strong {
  font-size: 26px;
  font-weight: 700;
}
.intro-stat span {
  font-size: 13px;
  color: var(--ui-muted);
}
.report-register {
  padding: 0;
  overflow: hidden;
}
.report-register .table-wrap {
  padding: 0 20px;
}
.report-register table {
  min-width: 760px;
}
.panel-head {
  padding: 16px 20px;
}
.panel-head h2 {
  margin: 0;
  font-size: 18px;
  font-weight: 700;
}
.panel-head p {
  font-size: 12px;
  margin: 8px 0 0;
}
.report-filter {
  display: flex;
  align-items: center;
  gap: 8px;
}
.report-cell {
  display: flex;
  align-items: center;
  gap: 14px;
  text-decoration: none;
  color: var(--ui-ink);
}
.report-cell strong {
  font-size: 14px;
  font-weight: 500;
}
.report-cell small {
  display: block;
  font-size: 12px;
  color: var(--ui-muted);
  margin-top: 5px;
}
.report-symbol {
  width: 36px;
  height: 36px;
  display: grid;
  place-items: center;
  border-radius: 10px;
  background: var(--ui-mist);
  color: var(--ui-blue);
}
.resident-link {
  text-decoration: none;
  color: var(--ui-blue);
}
.pagination {
  padding: 14px 20px;
  border-top: 1px solid var(--ui-border);
}
.modal-actions {
  display: flex;
  gap: 10px;
  justify-content: flex-end;
}
@media (max-width: 650px) {
  .report-intro {
    flex-wrap: wrap;
    gap: 12px 24px;
  }
  .intro-stat + .intro-stat {
    padding-left: 0;
    border: 0;
  }
}
</style>
