<script setup lang="ts">
import { revealListStart } from '@/ui/composables/interaction'
import { computed, ref } from 'vue'
import { useResidentList } from '@/features/residents/composables/useResidentList'
import { careLevel, residentStatus } from '@/shared/constants/status'
import type { Resident } from '@/shared/api/residents'
import UiIcon from '@/ui/components/UiIcon.vue'
import UiStatus from '@/ui/components/UiStatus.vue'
import UiModal from '@/ui/components/UiModal.vue'
import ResidentFormModal from './components/ResidentFormModal.vue'
const {
  rows,
  total,
  loading,
  errorText,
  query,
  formOpen,
  editing,
  assignmentBusy,
  assignmentError,
  canWrite,
  canManageAssignments,
  pageCount,
  load,
  resetAndLoad,
  changePage,
  openCreate,
  openEdit,
  saved,
  removeAssignment
} = useResidentList()
query.size = 12
const assignmentResidentId = ref<number | null>(null)
const assignmentResident = computed(() => rows.value.find((r) => r.id === assignmentResidentId.value) ?? null)
function uniqueCaregivers(resident: Resident) {
  return [...new Map(resident.caregivers.map((person) => [person.caregiverId, person])).values()]
}
function duplicateAssignments(resident: Resident) {
  return resident.caregivers.length - uniqueCaregivers(resident).length
}
const assignedCount = computed(() => rows.value.filter((r) => r.caregivers.length > 0).length)
const highCare = computed(() => rows.value.filter((r) => r.careLevel === 'HIGH').length)
const genders: Record<string, string> = { MALE: '男', FEMALE: '女', OTHER: '未说明' }
async function unassign(resident: Resident, id: number, name: string) {
  const count = resident.caregivers.filter((person) => person.caregiverId === id).length
  const question =
    count > 1
      ? `该护理员有 ${count} 条重复的生效分配，本次将解除其中一条。确认继续？`
      : `确认解除 ${name} 对 ${resident.name} 的护理分配？`
  if (window.confirm(question)) await removeAssignment(resident, id)
}
</script>
<template>
  <div class="page-stack">
    <header class="page-heading">
      <div>
        <h1>老人档案</h1>
      </div>
      <button v-if="canWrite" class="btn primary" @click="openCreate"><UiIcon name="plus" /> 新建档案</button>
    </header>
    <div class="resident-summary">
      <article>
        <span class="summary-icon"><UiIcon name="users" /></span>
        <div>
          <span>符合筛选的档案</span><strong>{{ loading || errorText ? '—' : total }} <small>份</small></strong>
        </div>
      </article>
      <article>
        <span
          class="summary-icon"
          :class="{ 'has-rate': !loading && !errorText && rows.length }"
          :style="{ '--ui-share': !loading && !errorText && rows.length ? `${(100 * highCare) / rows.length}%` : '0%' }"
          ><UiIcon name="heart"
        /></span>
        <div>
          <span>本页重点照护</span
          ><strong>{{ loading || errorText ? '—' : highCare }} <small>位高护理老人</small></strong>
        </div>
      </article>
      <article>
        <span
          class="summary-icon"
          :class="{ 'has-rate': !loading && !errorText && rows.length }"
          :style="{
            '--ui-share': !loading && !errorText && rows.length ? `${(100 * assignedCount) / rows.length}%` : '0%'
          }"
          ><UiIcon name="check-circle"
        /></span>
        <div>
          <span>本页已分配护理员</span
          ><strong
            >{{ loading || errorText ? '—' : assignedCount }}
            <small>/ {{ loading || errorText ? '—' : rows.length }} 位</small></strong
          >
        </div>
      </article>
    </div>
    <section class="panel directory">
      <div class="panel-head">
        <div>
          <h2>档案列表</h2>
        </div>
        <button class="btn icon-btn" aria-label="刷新档案" :disabled="loading" @click="load">
          <UiIcon name="refresh" />
        </button>
      </div>
      <form class="toolbar" @submit.prevent="resetAndLoad">
        <label class="search-field"
          ><UiIcon name="search" /><input
            v-model="query.keyword"
            type="search"
            aria-label="搜索老人姓名或档案号"
            placeholder="搜索姓名、档案号…" /></label
        ><select v-model="query.status" aria-label="档案状态" @change="resetAndLoad">
          <option value="">全部状态</option>
          <option value="ACTIVE">在册老人</option>
          <option value="LEFT">已离院</option>
          <option value="ARCHIVED">已归档</option></select
        ><button class="btn soft">搜索</button>
      </form>
      <div v-if="errorText || assignmentError" class="error-state" role="alert">
        {{ errorText || assignmentError }} <button class="btn small" @click="load">重试</button>
      </div>
      <div v-if="loading" class="empty-state" role="status" aria-busy="true">正在整理老人档案…</div>
      <div v-else-if="!rows.length" class="empty-state">
        <UiIcon name="users" :size="36" />
        <h3>暂无符合条件的档案</h3>
        <p>调整搜索条件，或为新入住的老人建立档案。</p>
      </div>
      <div v-else class="table-wrap">
        <table class="resident-table">
          <colgroup>
            <col style="width: 19%" />
            <col style="width: 13%" />
            <col style="width: 10%" />
            <col style="width: 20%" />
            <col style="width: 15%" />
            <col style="width: 10%" />
            <col style="width: 13%" />
          </colgroup>
          <thead>
            <tr>
              <th>老人 / 档案号</th>
              <th>基本信息</th>
              <th>护理等级</th>
              <th>负责护理员</th>
              <th>联系人</th>
              <th>状态</th>
              <th></th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="resident in rows" :key="resident.id">
              <td>
                <RouterLink :to="`/residents/${resident.id}`" class="resident-identity"
                  ><span class="avatar">{{ resident.name.slice(-2) }}</span>
                  <div>
                    <strong :title="resident.name">{{ resident.name }}</strong><small :title="resident.residentNo">{{
                      resident.residentNo
                    }}</small>
                  </div></RouterLink
                >
              </td>
              <td class="no-wrap">
                {{ genders[resident.gender] }}<small class="cell-sub">{{ resident.birthDate || '生日未登记' }}</small>
              </td>
              <td class="no-wrap"><UiStatus :value="resident.careLevel || undefined" :map="careLevel" /></td>
              <td class="caregiver-cell">
                <div class="caregiver-tags">
                  <span
                    v-for="caregiver in uniqueCaregivers(resident).slice(0, 1)"
                    :key="caregiver.caregiverId"
                    class="caregiver-tag"
                  >
                    <span class="caregiver-name" :title="caregiver.caregiverName">{{ caregiver.caregiverName }}</span>
                    <button
                      v-if="canManageAssignments"
                      :disabled="!!assignmentBusy"
                      :aria-label="`解除${caregiver.caregiverName}的分配`"
                      @click="unassign(resident, caregiver.caregiverId, caregiver.caregiverName)"
                    >
                      ×
                    </button>
                  </span>
                  <button
                    v-if="uniqueCaregivers(resident).length > 1"
                    class="more-caregivers"
                    :aria-label="`查看${resident.name}的完整护理员名单`"
                    @click="assignmentResidentId = resident.id"
                  >
                    另 {{ uniqueCaregivers(resident).length - 1 }} 位
                  </button>
                  <span v-if="!resident.caregivers.length" class="muted">待分配</span>
                </div>
                <button
                  v-if="duplicateAssignments(resident)"
                  class="duplicate-notice"
                  @click="assignmentResidentId = resident.id"
                >
                  {{ duplicateAssignments(resident) }} 条重复分配 · 查看
                </button>
              </td>
              <td>
                <span class="contact-name" :title="resident.contactName">{{ resident.contactName || '—' }}</span><small
                  class="cell-sub"
                  >{{ resident.contactPhone || '未登记电话' }}</small
                >
              </td>
              <td class="no-wrap"><UiStatus :value="resident.status" :map="residentStatus" /></td>
              <td class="no-wrap">
                <div class="row-actions">
                  <button v-if="canWrite" class="btn small" @click="openEdit(resident)">编辑</button
                  ><RouterLink
                    :to="`/residents/${resident.id}`"
                    class="btn icon-btn"
                    :aria-label="`查看${resident.name}档案`"
                    ><UiIcon name="arrow-up-right"
                  /></RouterLink>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <footer class="pagination" @click="revealListStart">
        <span class="muted">共 {{ total }} 份档案 · 第 {{ query.page }} / {{ pageCount }} 页</span>
        <div class="row-actions">
          <button class="btn small" :disabled="query.page <= 1 || loading" @click="changePage(query.page - 1)">
            上一页</button
          ><button class="btn small" :disabled="query.page >= pageCount || loading" @click="changePage(query.page + 1)">
            下一页
          </button>
        </div>
      </footer>
    </section>
    <ResidentFormModal v-model="formOpen" :resident="editing" @saved="saved" />
    <UiModal
      :model-value="assignmentResidentId !== null"
      :title="`${assignmentResident?.name || '老人'} · 护理员分配`"
      width="560px"
      :busy="!!assignmentBusy"
      @update:model-value="assignmentResidentId = null"
    >
      <div v-if="assignmentResident" class="assignment-list">
        <p class="muted">
          {{ uniqueCaregivers(assignmentResident).length }} 位护理员 ·
          {{ assignmentResident.caregivers.length }} 条生效分配记录
        </p>
        <p v-if="duplicateAssignments(assignmentResident)" class="error-state">
          存在同一护理员的重复分配记录，以下保留全部记录供核对。
        </p>
        <div v-if="assignmentError" class="error-state" role="alert">{{ assignmentError }}</div>
        <div
          v-for="(person, index) in assignmentResident.caregivers"
          :key="`${person.caregiverId}:${index}`"
          class="assignment-person"
        >
          <span class="avatar">{{ person.caregiverName.slice(-2) }}</span>
          <div class="assignment-copy">
            <strong :title="person.caregiverName">{{ person.caregiverName }}</strong><small class="muted"
              >{{ person.startDate }} 起负责照护</small
            >
          </div>
          <button
            v-if="canManageAssignments"
            class="btn small"
            :disabled="!!assignmentBusy"
            @click="unassign(assignmentResident, person.caregiverId, person.caregiverName)"
          >
            解除分配
          </button>
        </div>
        <RouterLink :to="`/residents/${assignmentResident.id}`" class="btn soft"
          >查看完整档案<UiIcon name="arrow-up-right" :size="16"
        /></RouterLink>
      </div>
    </UiModal>
  </div>
</template>
<style scoped>
@property --ui-share {
  syntax: '<percentage>';
  inherits: false;
  initial-value: 0%;
}
.resident-summary {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 16px;
}
.resident-summary article {
  display: flex;
  gap: 12px;
  align-items: center;
  padding: 14px 16px;
  border-radius: 16px;
  background: color-mix(in srgb, var(--ui-mist) 50%, white);
}
.resident-summary article:nth-child(2) {
  background: color-mix(in srgb, var(--ui-glass) 23%, white);
}
.resident-summary article:nth-child(3) {
  background: var(--ui-cream);
}
.summary-icon {
  flex-shrink: 0;
  display: grid;
  place-items: center;
  background: white;
  width: 38px;
  height: 38px;
  border-radius: 50%;
  color: var(--ui-blue);
}
.summary-icon.has-rate {
  transition: --ui-share 480ms var(--ui-ease-out);
  background:
    linear-gradient(white, white) padding-box,
    conic-gradient(var(--ui-blue) var(--ui-share), #dbe4ec 0) border-box;
  border: 3px solid transparent;
}
.resident-summary article div {
  display: grid;
  gap: 4px;
}
.resident-summary article div > span {
  font-size: 13px;
  color: var(--ui-muted);
}
.resident-summary strong {
  font-size: 25px;
  font-weight: 700;
}
.resident-summary small {
  font-size: 12px;
  font-weight: 400;
  color: var(--ui-muted);
}
.directory {
  padding: 18px;
}
.directory .panel-head {
  margin-bottom: 14px;
}
.directory .toolbar {
  margin-bottom: 4px;
}
.panel-head h2 {
  margin: 0;
}
.panel-head p {
  margin: 8px 0 0;
  font-size: 13px;
}
.search-field {
  display: flex;
  align-items: center;
  gap: 10px;
  flex: 1;
  max-width: 400px;
  border: 1px solid var(--ui-border);
  background: var(--ui-surface);
  border-radius: 30px;
  padding: 0 16px;
}
.search-field input {
  border: 0 !important;
  background: transparent !important;
  min-width: 0;
  width: 100%;
}
.resident-identity {
  display: flex;
  align-items: center;
  gap: 12px;
  color: inherit;
  text-decoration: none;
}
.resident-identity div {
  min-width: 0;
  display: grid;
  gap: 5px;
}
.resident-identity small,
.cell-sub {
  display: block;
  font-size: 12px;
  color: var(--ui-muted);
  margin-top: 5px;
}
.caregiver-tags,
.row-actions {
  display: flex;
  align-items: center;
  gap: 7px;
  flex-wrap: nowrap;
}
.caregiver-tag {
  display: inline-flex;
  align-items: center;
  min-width: 0;
  max-width: 110px;
  padding: 6px 10px;
  background: var(--ui-cream);
  border-radius: 20px;
  white-space: nowrap;
  font-size: 12px;
}
.caregiver-tag button {
  border: 0;
  background: transparent;
  cursor: pointer;
  padding-left: 7px;
  color: var(--ui-muted);
}
.resident-table {
  table-layout: fixed;
  min-width: 880px;
}
.resident-table td {
  padding-top: 12px;
  padding-bottom: 12px;
}
.no-wrap,
.cell-sub {
  white-space: nowrap;
}
.resident-identity strong,
.resident-identity small,
.contact-name,
.caregiver-name,
.assignment-copy strong {
  display: block;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.caregiver-name {
  min-width: 0;
}
.caregiver-tag button {
  flex-shrink: 0;
}
.caregiver-cell {
  max-width: 200px;
}
.more-caregivers,
.duplicate-notice {
  padding: 0;
  border: 0;
  background: transparent;
  color: var(--ui-blue);
  font-size: 12px;
  white-space: nowrap;
}
.more-caregivers {
  flex-shrink: 0;
}
.duplicate-notice {
  display: block;
  margin-top: 7px;
  color: var(--ui-muted);
}
.assignment-list {
  display: grid;
  gap: 18px;
}
.assignment-list > p {
  font-size: 13px;
}
.assignment-person {
  display: flex;
  align-items: center;
  gap: 12px;
  padding-bottom: 16px;
  border-bottom: 1px solid var(--ui-border);
}
.assignment-copy {
  display: grid;
  gap: 6px;
  flex: 1;
  min-width: 0;
}
.assignment-copy strong {
  font-size: 14px;
  font-weight: 500;
}
.assignment-copy small {
  font-size: 12px;
}
@media (max-width: 850px) {
  .resident-summary {
    grid-template-columns: 1fr;
  }
  .directory {
    padding: 18px;
  }
  .resident-summary article {
    padding: 18px;
  }
}
</style>
