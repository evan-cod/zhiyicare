<script setup lang="ts">
import { revealListStart } from '@/ui/composables/interaction'
const props = defineProps<{ pending?: boolean }>()
import { computed, ref } from 'vue'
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
} = useReportList(props.pending)
const currentPending = computed(() => rows.value.filter((r) => r.reviewStatus === 'PENDING').length)
// Status counts belong to the current page, while the query filters the full register.
const previewStatus = ref('')
const distribution = computed(() => {
  const counts = new Map<string, number>()
  for (const row of rows.value) counts.set(row.reviewStatus, (counts.get(row.reviewStatus) ?? 0) + 1)
  const ordered = [...new Set([...Object.keys(reviewStatus), ...counts.keys()])]
  return ordered
    .filter((key) => counts.has(key))
    .map((key) => ({
      key,
      count: counts.get(key)!,
      name: reviewStatus[key]?.label ?? key,
      tone: reviewStatus[key]?.tone ?? 'neutral'
    }))
})
const selectedStatus = computed(() => distribution.value.find((row) => row.key === previewStatus.value))
function chooseStatus(key: string) {
  previewStatus.value = ''
  setReviewStatus(query.reviewStatus === key ? '' : key)
}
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
      <div v-if="!listError && rows.length" class="review-distribution" role="group" aria-label="本页审核状态分布">
        <div class="review-summary">
          <span>本页审核分布</span>
          <span v-if="loading" role="status">更新中…</span>
          <span v-else-if="selectedStatus" class="ui-value" :key="selectedStatus.key"
            >{{ selectedStatus.name }} {{ selectedStatus.count }} 份 ·
            {{ Math.round((selectedStatus.count * 100) / rows.length) }}%</span
          >
          <button v-else-if="query.reviewStatus" class="reset-status" :disabled="loading" @click="setReviewStatus('')">
            清除筛选
          </button>
          <span v-else>共 {{ rows.length }} 份</span>
        </div>
        <div class="review-bar">
          <button
            v-for="item in distribution"
            :key="item.key"
            :class="`part-${item.tone}`"
            :data-status="item.key"
            :style="{ flexGrow: item.count }"
            :data-highlighted="selectedStatus?.key === item.key"
            tabindex="-1"
            :aria-label="`${item.name} ${item.count} 份`"
            :disabled="loading || !reviewStatus[item.key]"
            @pointerenter="$event.pointerType !== 'touch' && (previewStatus = item.key)"
            @pointerleave="previewStatus = ''"
            @mousedown.prevent
            @click="chooseStatus(item.key)"
          ></button>
        </div>
        <div class="review-key">
          <button
            v-for="item in distribution"
            :key="item.key"
            :class="`part-${item.tone}`"
            :data-status="item.key"
            :data-highlighted="selectedStatus?.key === item.key"
            :aria-label="`${item.name} ${item.count} 份，${query.reviewStatus === item.key ? '清除筛选' : '筛选此状态'}`"
            :aria-pressed="query.reviewStatus === item.key"
            :disabled="loading || !reviewStatus[item.key]"
            @pointerenter="$event.pointerType !== 'touch' && (previewStatus = item.key)"
            @pointerleave="previewStatus = ''"
            @focus="previewStatus = item.key"
            @blur="previewStatus = ''"
            @click="chooseStatus(item.key)"
          >
            <i></i>{{ item.name }}
          </button>
        </div>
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
      <div v-else-if="loading && !rows.length" class="empty-state" role="status" aria-busy="true">
        正在加载体检报告…
      </div>
      <div v-else-if="!rows.length" class="empty-state">
        <UiIcon name="file" :size="42" />
        <template v-if="query.reviewStatus"
          ><h3>没有符合筛选条件的报告</h3>
          <button class="btn small" @click="setReviewStatus('')">查看全部报告</button>
        </template>
        <template v-else>
          <h3>还没有体检报告</h3>
          <p v-if="auth.can('report:create')">创建报告，关联老人并补充体检资料。</p>
          <button v-if="auth.can('report:create')" class="btn primary" @click="openCreate">新建报告</button>
        </template>
      </div>
      <div v-else class="table-wrap" :aria-busy="loading" :inert="loading">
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
      <footer class="pagination" @click="revealListStart">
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
.review-distribution {
  width: min(48%, 380px);
  margin-left: auto;
  font-size: 12px;
  font-variant-numeric: tabular-nums;
}
.review-summary {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  min-height: 20px;
}
.reset-status {
  padding: 0;
  border: 0;
  background: transparent;
  color: var(--ui-blue);
  font-size: 12px;
}
.reset-status:hover {
  text-decoration: underline;
}
.review-bar {
  display: flex;
  align-items: center;
  gap: 2px;
}
.review-bar button {
  flex-basis: 0;
  padding: 0;
  height: 24px;
  border: 0;
  background: none;
  border-radius: 5px;
  transition: flex-grow var(--ui-motion-slow) var(--ui-ease-out);
}
.review-bar button::before {
  content: '';
  display: block;
  height: 8px;
  border-radius: 3px;
  background: var(--ui-part, var(--ui-glass));
  transition:
    transform var(--ui-motion-base) var(--ui-ease-out),
    box-shadow var(--ui-motion-fast);
}
.part-jade {
  --ui-part: var(--ui-success);
}
.part-amber {
  --ui-part: #7d5b17;
}
.part-coral {
  --ui-part: var(--ui-danger);
}
[data-status='PENDING'] {
  --ui-part: var(--ui-blue);
}
.review-key {
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  gap: 4px 10px;
}
.review-key button {
  padding: 2px 0;
  background: transparent;
  color: var(--ui-ink);
  border: 0;
  display: flex;
  gap: 4px;
  align-items: center;
  white-space: nowrap;
}
.review-key [data-highlighted='true'] {
  text-decoration: underline;
  text-underline-offset: 3px;
}
.review-key i {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: var(--ui-part, var(--ui-glass));
}
.review-bar button:enabled:is(:hover, :focus-visible, [data-highlighted='true'])::before {
  box-shadow: 0 0 0 2px #88a8d935;
}
@media (prefers-reduced-motion: no-preference) {
  .review-bar button:enabled:is(:hover, :focus-visible, [data-highlighted='true'])::before {
    transform: scaleY(1.45);
  }
  .review-bar {
    transform-origin: left;
    animation: ui-fill-in var(--ui-motion-slow) var(--ui-ease-out);
  }
}
@media (max-width: 1040px) {
  .report-intro {
    flex-wrap: wrap;
    gap: 12px 24px;
  }
  .review-distribution {
    width: 100%;
  }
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
  padding: 16px 20px 8px;
  margin-bottom: 0;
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
